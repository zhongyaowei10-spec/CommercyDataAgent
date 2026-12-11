param([string] $ProjectName = 'commerce-dataagent-task3-test')

$ErrorActionPreference = 'Stop'
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    if ($ProjectName -notmatch '-test$') { throw 'Use an isolated test Compose project.' }
    $port = docker compose -p $ProjectName port app 8080
    if ($LASTEXITCODE -or $port -notmatch '^127\.0\.0\.1:\d+$') { throw 'Test application is unavailable.' }
    $base = "http://$port"
    function Assert-Value($actual, $expected, [string] $label) {
        if ($actual -ne $expected) { throw "$label expected [$expected], got [$actual]" }
    }
    function Sql([string] $statement) {
        $result = $statement | docker compose -p $ProjectName exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -N -u "$MYSQL_USER" "$MYSQL_DATABASE"'
        if ($LASTEXITCODE) { throw 'Analytics fixture SQL failed.' }
        $result
    }
    function Sign-In([string] $username) {
        $csrf = Invoke-RestMethod "$base/api/auth/csrf" -SessionVariable browser
        $null = Invoke-WebRequest "$base/api/auth/login" -Method Post -WebSession $browser -Body @{
            username = $username; password = 'CommerceDemo123!'
        } -Headers @{ $csrf.headerName = $csrf.token }
        $browser
    }
    function Get-Data($browser, [string] $path, [int] $expected = 200) {
        $response = Invoke-WebRequest "$base$path" -WebSession $browser -SkipHttpErrorCheck
        Assert-Value $response.StatusCode $expected $path
        $content = $response.Content
        if ($content -is [byte[]]) { $content = [Text.Encoding]::UTF8.GetString($content) }
        if ($content) { ConvertFrom-Json -InputObject $content -NoEnumerate }
    }
    $operator = Sign-In 'operator-a'
    $customer = Sign-In 'customer-a'
    $admin = Sign-In 'admin'
    $prefix = '/api/admin/analytics'
    $dates = 'startDate=2026-12-09&endDate=2026-12-09'
    $null = Get-Data $operator "$prefix/dashboard?$dates"

    $fixture = "MET-$([guid]::NewGuid().ToString('N'))"
    $ids = @()
    try {
        $homeSku = [long](Sql "INSERT INTO skus (sku_code, name, category_id, unit_price, stock_quantity) VALUES ('$fixture-H','指标家居',1,129,20); SELECT LAST_INSERT_ID();")
        $digitalSku = [long](Sql "INSERT INTO skus (sku_code, name, category_id, unit_price, stock_quantity) VALUES ('$fixture-D','指标数码',2,60,20); SELECT LAST_INSERT_ID();")
        $ids = @($homeSku, $digitalSku)
        $orderId = [long](Sql "SET time_zone='+00:00'; INSERT INTO orders (order_number,customer_id,order_status,total_amount,created_at) VALUES ('$fixture',1,'PENDING_SHIPMENT',318,'2026-12-08 15:55:00'); SELECT LAST_INSERT_ID();")
        $null = Sql "SET time_zone='+00:00'; INSERT INTO order_items (order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity) VALUES ($orderId,$homeSku,'$fixture-H','指标家居',1,'家居',129,2),($orderId,$digitalSku,'$fixture-D','指标数码',2,'数码',60,1); INSERT INTO order_events (order_id,event_type,amount,occurred_at) VALUES ($orderId,'PAYMENT',318,'2026-12-08 16:05:00');"

        $data = Get-Data $operator "$prefix/dashboard?$dates"
        Assert-Value $data.ruleVersion 'V1' 'Fixed release'
        Assert-Value $data.metrics.paidAmount 318 'MET-01 paid'
        Assert-Value $data.metrics.paidOrders 1 'MET-01 distinct orders'
        Assert-Value $data.metrics.quantity 3 'MET-01 quantity'
        Assert-Value $data.metrics.refundAmount 0 'MET-01 no refund'
        $bounded = Get-Data $operator "$prefix/details?metric=paidAmount&rangeStart=2026-12-08T16:00:00Z&rangeEnd=2026-12-08T16:05:00Z"
        Assert-Value $bounded.items.Count 0 'Drill-down retains exclusive query cutoff'
        Assert-Value ([DateTimeOffset]$data.range.start) ([DateTimeOffset]'2026-12-08T16:00:00Z') 'Beijing lower bound'
        Assert-Value ([DateTimeOffset]$data.range.end) ([DateTimeOffset]'2026-12-09T16:00:00Z') 'Beijing exclusive upper bound'
        $homeMetrics = Get-Data $operator "$prefix/dashboard?$dates&categoryId=1"
        Assert-Value $homeMetrics.metrics.paidAmount 258 'MET-02 home amount'
        Assert-Value $homeMetrics.metrics.quantity 2 'MET-02 home quantity'
        Assert-Value $homeMetrics.metrics.paidOrders 1 'MET-02 category distinct'
        $digital = Get-Data $operator "$prefix/dashboard?$dates&skuId=$digitalSku"
        Assert-Value $digital.metrics.paidAmount 60 'MET-02 SKU amount'
        Assert-Value $digital.metrics.paidOrders 1 'MET-02 SKU distinct'

        $null = Sql "UPDATE skus SET category_id=2, unit_price=159, name='Updated' WHERE id=$homeSku;"
        $historical = Get-Data $operator "$prefix/dashboard?$dates&categoryId=1"
        Assert-Value $historical.metrics.paidAmount 258 'Historical snapshot amount and category'
        $null = Sql "SET time_zone='+00:00'; INSERT INTO order_events (order_id,event_type,amount,occurred_at) VALUES ($orderId,'REFUND',318,'2026-12-09 16:08:00');"
        $refund = Get-Data $operator "$prefix/dashboard?startDate=2026-12-10&endDate=2026-12-10"
        Assert-Value $refund.metrics.paidAmount 0 'MET-03 no payment on refund day'
        Assert-Value $refund.metrics.refundAmount 318 'MET-03 refund day'
        Assert-Value (Get-Data $operator "$prefix/dashboard?$dates").metrics.paidAmount 318 'MET-03 original payment unchanged'
        $empty = Get-Data $operator "$prefix/dashboard?startDate=2020-01-01&endDate=2020-01-02"
        Assert-Value $empty.metrics.paidAmount 0 'MET-04 empty amount'
        Assert-Value $empty.metrics.paidOrders 0 'MET-04 empty count'
        Assert-Value $empty.categoryRanking.Count 0 'MET-04 empty ranking'
        $zero = Get-Data $operator "$prefix/dashboard?$dates&compare=true"
        Assert-Value $zero.comparison.paidDifference 318 'MET-06 zero-base difference'
        Assert-Value $zero.comparison.paidChangePercent $null 'MET-06 percentage unavailable'
        Assert-Value $zero.comparison.ruleVersion $zero.ruleVersion 'Comparison pins release'

        $before = [long](Sql "SET time_zone='+00:00'; INSERT INTO orders (order_number,customer_id,order_status,total_amount,created_at) VALUES ('$fixture-BEFORE',1,'COMPLETED',100,'2026-12-01 16:00:00'); SELECT LAST_INSERT_ID();")
        $cutoff = [long](Sql "SET time_zone='+00:00'; INSERT INTO orders (order_number,customer_id,order_status,total_amount,created_at) VALUES ('$fixture-CUTOFF',1,'COMPLETED',900,'2026-12-01 16:00:00'); SELECT LAST_INSERT_ID();")
        $null = Sql "SET time_zone='+00:00'; INSERT INTO order_items (order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity) VALUES ($before,$homeSku,'$fixture-H','指标家居',1,'家居',100,1),($cutoff,$homeSku,'$fixture-H','指标家居',1,'家居',900,1); INSERT INTO order_events (order_id,event_type,amount,occurred_at) VALUES ($before,'PAYMENT',100,'2026-12-02 15:59:59'),($cutoff,'PAYMENT',900,'2026-12-02 16:00:00');"
        $comparison = Get-Data $operator "$prefix/dashboard?$dates&compare=true"
        Assert-Value $comparison.comparison.previousMetrics.paidAmount 100 'MET-05 cutoff excluded'
        Assert-Value $comparison.comparison.paidDifference 218 'MET-05 difference'
        Assert-Value $comparison.comparison.paidChangePercent 218 'MET-05 percentage'

        $details = Get-Data $operator "$prefix/details?$dates&metric=paidAmount&categoryId=1"
        Assert-Value $details.items.Count 1 'MET-07 scoped detail'
        Assert-Value $details.items[0].amount 258 'MET-07 detail amount'
        Assert-Value $details.items[0].productName '指标家居' 'MET-07 historical name'
        $sensitive = $details | ConvertTo-Json -Depth 8
        if ($sensitive -match '"(phone|street|recipient|passwordHash)"') { throw 'Analytics exposed private fulfillment fields.' }
        $data = Get-Data $operator "$prefix/dashboard?$dates"
        Assert-Value $data.categoryRanking[0].label '家居' 'MET-07 ranking order'
        Assert-Value $data.categoryRanking[0].value 258 'MET-07 home ranking'
        Assert-Value $data.categoryRanking[1].value 60 'MET-07 digital ranking'
        Assert-Value $data.trend[0].value 318 'MET-07 daily payment'
        Assert-Value (Get-Data $operator "$prefix/details?startDate=2020-01-01&endDate=2020-01-01&metric=paidAmount").items.Count 0 'Empty detail'
        Assert-Value (Get-Data $operator "$prefix/details?$dates&metric=paidAmount&limit=1").items.Count 1 'Detail page bound'
        $null = Get-Data $customer "$prefix/dashboard?$dates" 403
        $null = Get-Data $customer "$prefix/details?$dates&metric=paidAmount" 403
        $null = Get-Data $operator "$prefix/dashboard?startDate=2026-12-10&endDate=2026-12-09" 400
        $null = Get-Data $operator "$prefix/details?$dates&metric=unknown" 400
        $null = Get-Data $operator "$prefix/details?$dates&metric=paidAmount&limit=100000" 400
        $null = Get-Data $admin "$prefix/dashboard?$dates"
        $fields = Get-Data $operator "$prefix/fields"
        if ('LINE_AMOUNT' -notin $fields.id -or 'ORDER_CREATED_AT' -notin $fields.id) { throw 'Missing business fields.' }
        $null = Sql "INSERT INTO analytics_rules (release_version,metric_id,label,operation,left_metric,right_metric) VALUES ('V1','net','净额','SUBTRACT','paidAmount','refundAmount'),('V1','refundRatio','退款比率','RATIO','refundAmount','paidAmount');"
        Assert-Value (Get-Data $operator "$prefix/dashboard?startDate=2026-12-09&endDate=2026-12-10").metrics.net 0 'Combined net amount'
        Assert-Value (Get-Data $operator "$prefix/dashboard?startDate=2026-12-10&endDate=2026-12-10").metrics.refundRatio $null 'Zero denominator ratio'
        $ratioResult = Get-Data $operator "$prefix/dashboard?startDate=2026-12-10&endDate=2026-12-10"
        if ($ratioResult.metricMessages.refundRatio -notmatch '分母') { throw 'Unavailable derived ratio requires a calculation reason.' }
        $null = Sql "UPDATE analytics_rules SET value_field='PRODUCT_NAME' WHERE release_version='V1' AND metric_id='paidAmount';"
        $null = Get-Data $operator "$prefix/dashboard?$dates" 503
        $null = Sql "UPDATE analytics_rules SET value_field='LINE_AMOUNT' WHERE release_version='V1' AND metric_id='paidAmount';"
        $null = Sql "INSERT INTO analytics_releases (version) VALUES ('MET-V2'); INSERT INTO analytics_rules (release_version,metric_id,label,event_type,time_field,value_field,aggregation,operation,left_metric,right_metric) SELECT 'MET-V2',metric_id,label,event_type,'ORDER_CREATED_AT',value_field,aggregation,operation,left_metric,right_metric FROM analytics_rules WHERE release_version='V1'; UPDATE analytics_active_release SET release_version='MET-V2' WHERE singleton_id=1;"
        $versioned = Get-Data $operator "$prefix/dashboard?$dates&compare=true"
        Assert-Value $versioned.ruleVersion 'MET-V2' 'New query selects active version'
        Assert-Value $versioned.comparison.ruleVersion 'MET-V2' 'Comparison same active version'
        Assert-Value $versioned.metrics.paidAmount 0 'New active rules recalculate'
        $pinned = Get-Data $operator "$prefix/details?$dates&metric=paidAmount&ruleVersion=V1"
        Assert-Value $pinned.ruleVersion 'V1' 'Detail pins displayed query version'
        Assert-Value ($pinned.items.amount | Measure-Object -Sum).Sum 318 'Pinned detail retains actual date interpretation'
        $null = Sql "UPDATE analytics_active_release SET release_version='V1' WHERE singleton_id=1;"
        $null = Sql "UPDATE analytics_rules SET time_field='ORDER_CREATED_AT' WHERE release_version='V1' AND metric_id='paidAmount';"
        Assert-Value (Get-Data $operator "$prefix/dashboard?$dates").metrics.paidAmount 0 'Structured rule reads selected time field'
        Assert-Value (Get-Data $operator "$prefix/dashboard?startDate=2026-12-08&endDate=2026-12-08").metrics.paidAmount 318 'Rule maps payment to created date'
        'MET-01 through MET-07 passed'
    }
    finally {
        $null = Sql "UPDATE analytics_active_release SET release_version='V1' WHERE singleton_id=1; DELETE FROM analytics_rules WHERE release_version='MET-V2'; DELETE FROM analytics_releases WHERE version='MET-V2'; DELETE FROM analytics_rules WHERE release_version='V1' AND metric_id IN ('net','refundRatio'); UPDATE analytics_rules SET time_field='EVENT_OCCURRED_AT', value_field='LINE_AMOUNT' WHERE release_version='V1' AND metric_id='paidAmount';"
        $null = Sql "DELETE FROM orders WHERE order_number LIKE '$fixture%';"
        if ($ids.Count) { $null = Sql ("DELETE FROM skus WHERE id IN (" + ($ids -join ',') + ");") }
    }
}
finally {
    Pop-Location
}
