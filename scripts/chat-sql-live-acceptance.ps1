param(
  [string]$Base='http://127.0.0.1:18129',
  [string]$MySqlContainer='commerce-chat-sql-protocol-mysql-1',
  [switch]$Resume,
  [switch]$Recheck,
  [string]$Output='.superpowers/sdd/2026-12-12-chat-agent-sql-agent-protocol/live-acceptance.json'
)
$ErrorActionPreference='Stop'
if ($Base -notmatch '^http://127\.0\.0\.1:18129$' -or $MySqlContainer -ne 'commerce-chat-sql-protocol-mysql-1') { throw 'This acceptance script is restricted to its isolated local project.' }
function Login([string]$name) {
  $csrf=Invoke-RestMethod "$Base/api/auth/csrf" -SessionVariable browser
  $null=Invoke-WebRequest "$Base/api/auth/login" -Method Post -WebSession $browser -Body @{username=$name;password='CommerceDemo123!'} -Headers @{$csrf.headerName=$csrf.token}
  return $browser
}
function Post($browser,[string]$path,$body) {
  $csrf=Invoke-RestMethod "$Base/api/auth/csrf" -WebSession $browser
  $payload=ConvertTo-Json -InputObject $body -Depth 25 -Compress
  return Invoke-RestMethod "$Base$path" -Method Post -WebSession $browser -Headers @{$csrf.headerName=$csrf.token} -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($payload)) -TimeoutSec 90
}
function Executions([string]$runId) {
  $null=[guid]::Parse($runId)
  $value="SELECT COUNT(*) FROM agent_sql_runs WHERE run_id='$runId' AND executed_at IS NOT NULL;" | docker exec -i -e MYSQL_PWD=commerce-test $MySqlContainer mysql --default-character-set=utf8mb4 -N -ucommerce commerce
  if ($LASTEXITCODE -ne 0) { throw 'Audit read failed' }
  return [int]$value
}
function Total($turn) {
  $index=-1
  for($i=0;$i -lt $turn.sqlResult.columns.Count;$i++){if($turn.sqlResult.columns[$i].unit -in @('CNY','元')){$index=$i;break}}
  if($index -lt 0){throw 'Missing proven monetary unit'}
  [decimal]$total=0
  foreach($row in $turn.sqlResult.rows){$total += [decimal]$row[$index]}
  return $total
}
$previous=$null
if($Resume -and (Test-Path -LiteralPath $Output)){$previous=Get-Content -LiteralPath $Output -Raw -Encoding utf8 | ConvertFrom-Json}
$operator=Login 'operator-a'
if($previous){
  $knowledge=$previous.knowledge;$catalog=$previous.catalog;$order=@{orderNumber=$previous.order};$conversation=@{id=$previous.conversation}
  if($Recheck){$conversation=Post $operator '/api/admin/agent/conversations' @{};$previous.results=@()}
} else {
  $admin=Login 'admin'
  $knowledge=Post $admin '/api/admin/knowledge/active-index' @{}
  if($knowledge.dimensions -ne 1024 -or $knowledge.modelId -notlike 'qwen3-embedding:0.6b@*'){throw 'Unexpected embedding identity'}
  $catalog=Post $admin '/api/admin/agent/sql/prepare-index' @{}
  $customer=Login 'customer-a'
  $order=Post $customer '/api/customer/orders' @{items=@(@{skuId=1;quantity=2;unitPrice=129},@{skuId=2;quantity=1;unitPrice=60});address=@{recipient='隔离验收';phone='13800000000';street='协议验收测试地址'}}
  $paid=Post $customer "/api/customer/orders/$($order.orderNumber)/pay" @{}
  $conversation=Post $operator '/api/admin/agent/conversations' @{}
}
$cases=@(
  @{name='问候';question='你好';status='CHAT';executions=0},
  @{name='SQL概念';question='SQL 是什么？';status='CHAT';executions=0},
  @{name='口径解释';question='退款金额按哪一天算？';status='EXPLAIN';executions=0},
  @{name='本周实付';question='本周实付金额是多少？';status='QUERY';executions=1;amount=318},
  @{name='家居按天追问';question='只看家居，按天展开';status='QUERY';executions=1;amount=258},
  @{name='仅SQL';question='本周实付金额是多少？';status='SQL_GENERATED';executions=0;returnSql=$true;returnQueryResult=$false},
  @{name='仅结果覆盖文字SQL';question='帮我生成本周实付金额的 SQL';status='QUERY';executions=1;amount=258;returnSql=$false;returnQueryResult=$true},
  @{name='模糊销售额';question='销售额是多少？';status='CLARIFY';executions=0},
  @{name='转化率缺数据';question='昨天转化率是多少？';status='MISSING_DATA';executions=0}
)
$results=[System.Collections.Generic.List[object]]::new()
foreach($case in $cases) {
  $passed=@($previous.results | Where-Object {$_.name -eq $case.name -and $_.status -eq $case.status -and $_.executions -eq $case.executions})
  if($passed.Count -and (!$case.ContainsKey('amount') -or (Total $passed[0].turn) -eq $case.amount)){$results.Add($passed[0]);Write-Output "Preserved PASS $($case.name)";continue}
  $request=@{question=$case.question}
  if($case.ContainsKey('returnSql')){$request.returnSql=$case.returnSql;$request.returnQueryResult=$case.returnQueryResult}
  $turn=Post $operator "/api/admin/agent/conversations/$($conversation.id)/turns" $request
  $executions=Executions $turn.runId
  $record=[ordered]@{name=$case.name;question=$case.question;status=$turn.status;expected=$case.status;executions=$executions;path=$turn.path;version=$turn.releaseVersion;schemaVersion=$turn.schemaVersion;outputPreference=$turn.outputPreference;executionStatus=$turn.executionStatus;turn=$turn}
  $results.Add($record)
  [ordered]@{knowledge=$knowledge;catalog=$catalog;order=$order.orderNumber;conversation=$conversation.id;results=$results} | ConvertTo-Json -Depth 35 | Set-Content -LiteralPath $Output -Encoding utf8
  if($turn.status -ne $case.status -or $executions -ne $case.executions){throw "Case $($case.name) failed: status=$($turn.status), executions=$executions"}
  if($case.status -eq 'CHAT' -and ($turn.releaseVersion -or $turn.path -contains 'delegateSqlAgent' -or $turn.path -contains 'retrieveKnowledge')){throw 'Chat touched business dependencies'}
  if($case.ContainsKey('amount') -and (Total $turn) -ne $case.amount){throw "Case $($case.name) amount mismatch"}
  if($case.status -eq 'SQL_GENERATED' -and ($turn.sqlResult -or $turn.executionStatus -ne 'NOT_EXECUTED' -or !$turn.sql)){throw 'SQL-only contract failed'}
  if($case.ContainsKey('returnSql') -and !$case.returnSql -and ($turn.sql -or $turn.sqlParameters -or $turn.calculation)){throw 'Result-only projection leaked SQL'}
  Write-Output "PASS $($case.name): $($turn.status), executions=$executions"
}
Write-Output 'PASS: nine cases with real chat model, Ollama embedding, Milvus, MySQL and SQL audit.'
