param([string] $ProjectName = 'commerce-dataagent-task4-test', [ValidateSet('edit','preview','build','all')][string] $Stage = 'all')
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/pg-smoke-support.ps1"
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    if (!$ProjectName.EndsWith('-test')) { throw 'Use an isolated test project.' }
    $port = docker compose -p $ProjectName port app 8080
    if ($LASTEXITCODE -or $port -notmatch '^127\.0\.0\.1:\d+$') { throw 'Test app unavailable.' }
    $base = "http://$port"
    function Assert-Value($actual,$expected,$label) { if ($actual -ne $expected) { throw "$label expected [$expected], got [$actual]" } }
    function Login($name) {
        $csrf = Invoke-RestMethod "$base/api/auth/csrf" -SessionVariable browser
        $null = Invoke-WebRequest "$base/api/auth/login" -Method Post -WebSession $browser -Body @{
            username=$name; password='CommerceDemo123!'
        } -Headers @{$csrf.headerName=$csrf.token}
        $browser
    }
    function Request($browser,$path,$body=$null,$status=200,$method='GET') {
        $args = @{ Uri="$base$path"; WebSession=$browser; SkipHttpErrorCheck=$true; TimeoutSec=30; Method=$method }
        if ($method -ne 'GET') {
            $csrf=Invoke-RestMethod "$base/api/auth/csrf" -WebSession $browser
            $args.Headers=@{$csrf.headerName=$csrf.token}; $args.ContentType='application/json; charset=utf-8'
            $args.Body=ConvertTo-Json -InputObject $body -Depth 12
        }
        $response=Invoke-WebRequest @args
        Assert-Value $response.StatusCode $status $path
        $content=$response.Content
        if ($content -is [byte[]]) { $content=[Text.Encoding]::UTF8.GetString($content) }
        if ($content) { ConvertFrom-Json -InputObject $content -NoEnumerate }
    }
    function Sql($sql) {
        $result = Invoke-PgSmokeSql $ProjectName $sql
        if ($LASTEXITCODE) { throw 'Knowledge test SQL failed.' }
        $result
    }
    function Save-Rule($draft,$rule,$status=200) {
        Request $admin "/api/admin/knowledge/drafts/$($draft.id)/rules" @{revision=$draft.revision; rule=$rule} $status 'POST'
    }
    function Await-Build($version,$expected='INDEXED') {
        $deadline=[DateTime]::UtcNow.AddSeconds(100)
        do {
            $record=Request $admin "/api/admin/knowledge/builds/$version"
            if ($record.status -eq $expected) { return $record }
            if ($record.status -eq 'FAILED' -and $expected -ne 'FAILED') { throw "Index failed: $($record.error)" }
            Start-Sleep -Milliseconds 600
        } while ([DateTime]::UtcNow -lt $deadline)
        throw "Build timeout, status $($record.status)"
    }
    function Vector-Count($build) {
        Assert-Value $build.dimensions 64 'Explicit test vector dimensions'
        Sql "SELECT count(*) FROM knowledge.vectors_64 WHERE space_id='$($build.spaceId)' AND release_version='$($build.version)' AND kind='BUSINESS';"
    }

    $admin=Login 'admin'
    $operator=Login 'operator-a'
    $customer=Login 'customer-a'
    $draft=Request $admin '/api/admin/knowledge/drafts' @{} 201 'POST'
    $draftPath="/api/admin/knowledge/drafts/$($draft.id)"
    $tag='KNOW-'+[guid]::NewGuid().ToString('N')
    $entryIds=@()
    foreach ($kind in @('METRIC_DEFINITION','BUSINESS_ALIAS','QUESTION_EXAMPLE','FIELD_DEFINITION')) {
        $target=if ($kind -eq 'FIELD_DEFINITION') {'LINE_AMOUNT'} else {'paidAmount'}
        $draft=Request $admin "$draftPath/entries" @{
            revision=$draft.revision; knowledgeType=$kind; title="$tag-$kind"; body="实付金额口径 $tag";
            targetId=$target; enabled=$true; expectedIntent='QUERY'
        } 200 'POST'
        $entryIds+=($draft.entries | Where-Object title -EQ "$tag-$kind").entryId
    }
    $read=Request $admin $draftPath
    Assert-Value ($read.entries | Where-Object title -Like "$tag*").Count 4 'CFG-01 four knowledge types persist'
    $null=Request $operator "$draftPath/entries" @{revision=$draft.revision} 403 'POST'
    $null=Request $operator "$draftPath/builds" @{revision=$draft.revision} 403 'POST'
    $null=Request $customer $draftPath $null 403
    $null=Request $admin "$draftPath/entries" @{revision=0;knowledgeType='BUSINESS_ALIAS';title='stale';body='stale';targetId='paidAmount';enabled=$true} 409 'POST'
    try {
        $null=Sql "INSERT INTO knowledge_draft_entries(draft_id,entry_id,knowledge_type,title,body,target_id,enabled) SELECT $($draft.id),gen_random_uuid()::text,'BUSINESS_ALIAS','LIMIT_TEST','test','paidAmount',TRUE FROM generate_series(1,200);"
        $null=Request $admin "$draftPath/entries" @{revision=$draft.revision;entryId=[guid]::NewGuid().ToString();knowledgeType='BUSINESS_ALIAS';title='over limit';body='test';targetId='paidAmount';enabled=$true} 400 'POST'
    } finally {
        $null=Sql "DELETE FROM knowledge_draft_entries WHERE draft_id=$($draft.id) AND title='LIMIT_TEST';"
        $draft=Request $admin $draftPath
    }
    'CFG-01 and role isolation passed'

    if ($Stage -in @('preview','build','all')) {
        $id=[long](Sql "INSERT INTO orders(order_number,customer_id,order_status,total_amount,created_at) VALUES('$tag',1,'PENDING_SHIPMENT',318,'2026-12-08 15:55:00') RETURNING id;")
        try {
            $null=Sql "INSERT INTO order_items(order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity,product_id,product_code) VALUES($id,1,'HOME-01','家居快照',1,'家居',129,2,1,'HOME'),($id,2,'DIGITAL-01','数码快照',2,'数码',60,1,2,'DIGITAL'); INSERT INTO order_events(order_id,event_type,amount,occurred_at) VALUES($id,'PAYMENT',318,'2026-12-08 16:05:00'),($id,'REFUND',318,'2026-12-09 16:08:00');"
            $rule=$draft.rules | Where-Object metricId -EQ 'paidAmount'
            $rule.timeField='ORDER_CREATED_AT'
            $draft=Save-Rule $draft $rule
            $preview=Request $admin "$draftPath/preview" @{startDate='2026-12-08';endDate='2026-12-08'} 200 'POST'
            Assert-Value $preview.current.metrics.paidAmount 0 'CFG-02 unchanged active rule'
            Assert-Value $preview.candidate.metrics.paidAmount 318 'CFG-02 candidate creation date'
            $preview=Request $admin "$draftPath/preview" @{startDate='2026-12-09';endDate='2026-12-09'} 200 'POST'
            Assert-Value $preview.current.metrics.paidAmount 318 'CFG-02 active payment date'
            Assert-Value $preview.candidate.metrics.paidAmount 0 'CFG-02 candidate moved away'
            $rule.timeField='EVENT_OCCURRED_AT'; $draft=Save-Rule $draft $rule
            $draft=Save-Rule $draft @{metricId='net';label='净额';operation='SUBTRACT';leftMetric='paidAmount';rightMetric='refundAmount';dataset='ORDER_ITEMS';dimensions=@('DAY','SKU','CATEGORY')}
            $null=Save-Rule $draft @{metricId='net';label='净额';operation='SUBTRACT';leftMetric='paidAmount';rightMetric='refundAmount';dataset='ORDER_ITEMS';dimensions=@('DAY','SKU','CATEGORY');skuFilter=1} 400
            $draft=Save-Rule $draft @{metricId='ratio';label='退款比率';operation='RATIO';leftMetric='refundAmount';rightMetric='paidAmount';dataset='ORDER_ITEMS';dimensions=@('DAY','SKU','CATEGORY')}
            $preview=Request $admin "$draftPath/preview" @{startDate='2026-12-09';endDate='2026-12-10'} 200 'POST'
            Assert-Value $preview.candidate.metrics.net 0 'CFG-03 net amount'
            Assert-Value $preview.candidate.metrics.paidOrders 1 'CFG-03 distinct order'
            $preview=Request $admin "$draftPath/preview" @{startDate='2026-12-10';endDate='2026-12-10'} 200 'POST'
            Assert-Value $preview.candidate.metrics.ratio $null 'CFG-03 zero denominator'
            $rule.valueField='PRODUCT_NAME'; $draft=Save-Rule $draft $rule
            $validation=Request $admin "$draftPath/validate" @{} 400 'POST'
            if ($validation.detail -notmatch 'paidAmount|PRODUCT_NAME') { throw 'Field validation must locate the bad metric.' }
            $null=Request $admin "$draftPath/builds" @{revision=$draft.revision} 400 'POST'
            $rule.valueField='LINE_AMOUNT'; $draft=Save-Rule $draft $rule
            $null=Save-Rule $draft @{metricId='bad';label='错误';dataset='CUSTOM_SQL';dimensions=@('DAY')} 400
            $null=Save-Rule $draft @{metricId='bad';label='错误';dataset='ORDER_ITEMS';dimensions=@('CUSTOMER_ADDRESS')} 400
            $draft=Save-Rule $draft @{metricId='net';label='循环';operation='ADD';leftMetric='net';rightMetric='paidAmount';dataset='ORDER_ITEMS';dimensions=@('DAY','SKU','CATEGORY')}
            $null=Request $admin "$draftPath/validate" @{} 400 'POST'
            $draft=Save-Rule $draft @{metricId='net';label='净额';operation='SUBTRACT';leftMetric='paidAmount';rightMetric='refundAmount';dataset='ORDER_ITEMS';dimensions=@('DAY','SKU','CATEGORY')}
            $null=Request $admin "$draftPath/validate" @{} 200 'POST'
            'CFG-02 through CFG-05 passed'
        } finally {
            $null=Sql "DELETE FROM orders WHERE order_number='$tag';"
        }
    }
    if ($Stage -in @('build','all')) {
        $build=Request $admin "$draftPath/builds" @{revision=$draft.revision} 202 'POST'
        $duplicate=Request $admin "$draftPath/builds" @{revision=$draft.revision} 202 'POST'
        Assert-Value $duplicate.version $build.version 'Candidate submission idempotency'
        $built=Await-Build $build.version
        $null=Request $operator "/api/admin/analytics/details?startDate=2026-12-09&endDate=2026-12-09&ruleVersion=$($build.version)" $null 403
        Assert-Value (Vector-Count $built) $built.indexedCount 'Physical candidate vector count'
        $null=Sql "UPDATE knowledge_builds SET status='FAILED',error='Simulated interrupted completion' WHERE release_version='$($build.version)';"
        $null=Request $admin "/api/admin/knowledge/builds/$($build.version)/retry" @{} 202 'POST'
        $rebuilt=Await-Build $build.version
        Assert-Value (Vector-Count $rebuilt) $built.indexedCount 'Same primary keys upsert without duplicate vectors'
        Assert-Value $built.modelId 'test-hash-v1' 'Explicit test embedding identity'
        $found=Request $admin "/api/admin/knowledge/builds/$($build.version)/search" @{query=$tag;knowledgeType='BUSINESS_ALIAS'} 200 'POST'
        if ($entryIds[1] -notin $found.entryId) { throw 'Real pgvector version/type search missed candidate alias.' }
        Assert-Value (Sql "SELECT release_version FROM analytics_active_release WHERE singleton_id=1;") 'V1' 'Candidate build keeps active pointer'
        $entry=$draft.entries | Where-Object entryId -EQ $entryIds[1]
        $entry.enabled=$false
        $entry | Add-Member -NotePropertyName revision -NotePropertyValue $draft.revision -Force
        $draft=Request $admin "$draftPath/entries" $entry 200 'POST'
        $newBuild=Request $admin "$draftPath/builds" @{revision=$draft.revision} 202 'POST'
        $null=Await-Build $newBuild.version
        $newFound=Request $admin "/api/admin/knowledge/builds/$($newBuild.version)/search" @{query=$tag;knowledgeType='BUSINESS_ALIAS'} 200 'POST'
        if ($entryIds[1] -in $newFound.entryId) { throw 'Disabled alias leaked into new candidate.' }
        $oldFound=Request $admin "/api/admin/knowledge/builds/$($build.version)/search" @{query=$tag;knowledgeType='BUSINESS_ALIAS'} 200 'POST'
        if ($entryIds[1] -notin $oldFound.entryId) { throw 'Old frozen snapshot changed after editing draft.' }
        $null=Request $operator "/api/admin/knowledge/builds/$($build.version)/search" @{query=$tag} 403 'POST'
        # 保留PG及旧版读取，只拒绝测试应用向候选空间写入，模拟pgvector写入失败。
        $null=Sql "REVOKE INSERT,UPDATE ON knowledge.vectors_64 FROM commerce_app;"
        try {
            $entry=$draft.entries | Where-Object entryId -EQ $entryIds[0]
            $entry.body+=' retry'
            $entry | Add-Member -NotePropertyName revision -NotePropertyValue $draft.revision -Force
            $draft=Request $admin "$draftPath/entries" $entry 200 'POST'
            $failed=Request $admin "$draftPath/builds" @{revision=$draft.revision} 202 'POST'
            $failure=Await-Build $failed.version 'FAILED'
            if (!$failure.error) { throw 'Failed index must persist a reason.' }
        } finally {
            $null=Sql "GRANT INSERT,UPDATE ON knowledge.vectors_64 TO commerce_app;"
        }
        $null=Request $admin "/api/admin/knowledge/builds/$($failed.version)/retry" @{} 202 'POST'
        $retried=Await-Build $failed.version
        if ($retried.attempts -lt 2) { throw 'Retry attempt was not persisted.' }
        $null=Request $admin "/api/admin/knowledge/builds/$($failed.version)/retry" @{} 202 'POST'
        $again=Await-Build $failed.version
        Assert-Value $again.indexedCount $retried.indexedCount 'Idempotent indexed retry'
        'Real pgvector candidate snapshots, disabled entry isolation, failure and retry passed'
    }
} finally {
    Pop-Location
}
