$ErrorActionPreference='Stop'
$base='http://127.0.0.1:18090'
$project='commerce-dataagent-task5-test'
if (!$project.EndsWith('-test')) { throw 'Isolation required' }
function Login($username) {
  $csrf=Invoke-RestMethod "$base/api/auth/csrf" -SessionVariable browser
  $null=Invoke-WebRequest "$base/api/auth/login" -Method Post -WebSession $browser -Body @{username=$username;password='CommerceDemo123!'} -Headers @{$csrf.headerName=$csrf.token}
  return $browser
}
function Post($browser,$path,$body) {
  $csrf=Invoke-RestMethod "$base/api/auth/csrf" -WebSession $browser
  $json=ConvertTo-Json -InputObject $body -Depth 15 -Compress
  return Invoke-RestMethod "$base$path" -Method Post -WebSession $browser -Headers @{$csrf.headerName=$csrf.token} -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($json)) -TimeoutSec 120
}
function Sql($statement) {
  $output=$statement | docker compose -p $project exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -N -u "$MYSQL_USER" "$MYSQL_DATABASE"'
  if ($LASTEXITCODE -ne 0) { throw 'Fixture SQL failed' }
  return $output
}
$number='LIVE-AGT-'+[guid]::NewGuid().ToString('N')
try {
  $null=Sql "SET time_zone='+00:00'; INSERT INTO orders(order_number,customer_id,order_status,total_amount,created_at) VALUES('$number',1,'PENDING_SHIPMENT',318,'2026-12-08 15:55:00'); SET @id=LAST_INSERT_ID(); INSERT INTO order_items(order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity) VALUES(@id,1,'HOME-01','棉麻收纳篮',1,'家居',129,2),(@id,2,'DIGITAL-01','桌面充电线',2,'数码',60,1); INSERT INTO order_events(order_id,event_type,amount,occurred_at) VALUES(@id,'PAYMENT',318,'2026-12-08 16:05:00');"
  $admin=Login 'admin'
  $index=Post $admin '/api/admin/knowledge/active-index' @{}
  if ($index.version -ne 'V1' -or $index.modelId -notlike 'qwen3-embedding:0.6b@*' -or $index.dimensions -ne 1024) { throw 'Unexpected index identity' }
  $operator=Login 'operator-a'
  $session=Post $operator '/api/admin/agent/conversations' @{}
  $one=Post $operator "/api/admin/agent/conversations/$($session.id)/turns" @{question='2026-12-09 的付款金额是多少？'}
  if ($one.status -ne 'QUERY' -or $one.releaseVersion -ne 'V1' -or $one.conditions.metric -ne 'paidAmount' -or [decimal]$one.dashboard.metrics.paidAmount -ne 318) { throw ('Alias check failed: '+($one | ConvertTo-Json -Depth 6 -Compress)) }
  if (!($one.evidence | Where-Object { $_.entryId -eq '00000000-0000-0000-0000-000000000002' -and $_.version -eq 'V1' })) { throw 'Alias evidence absent' }
  $two=Post $operator "/api/admin/agent/conversations/$($session.id)/turns" @{question='只看家居，按天展开'}
  if ($two.status -ne 'QUERY' -or $two.conditions.categoryId -ne 1 -or $two.conditions.metric -ne 'paidAmount' -or [decimal]$two.dashboard.metrics.paidAmount -ne 258 -or [decimal]$two.dashboard.metrics.quantity -ne 2 -or $two.conditions.rangeStart -ne $one.conditions.rangeStart) { throw ('Follow-up failed: '+($two | ConvertTo-Json -Depth 6 -Compress)) }
  $three=Post $operator "/api/admin/agent/conversations/$($session.id)/turns" @{question='退款这笔钱算在哪个时间点？请解释统计口径。'}
  if ($three.status -ne 'EXPLAIN' -or $three.conditions.metric -ne 'refundAmount' -or !($three.evidence | Where-Object { $_.knowledgeType -eq 'FIELD_DEFINITION' -and $_.source -eq 'MILVUS' -and $_.entryId -eq '00000000-0000-0000-0000-000000000006' -and $_.version -eq 'V1' })) { throw ('Explanation failed: '+($three | ConvertTo-Json -Depth 6 -Compress)) }
  $results=[ordered]@{ index=$index; chatModel='deepseek-flash'; embedding='qwen3-embedding:0.6b'; dimensions=1024; milvus='milvusdb/milvus:v2.6.23'; version='V1'; alias=$one; followup=$two; explanation=$three }
  $results | ConvertTo-Json -Depth 25 | Set-Content -Encoding utf8 '.superpowers/sdd/2026-12-11-deliver-commerce-mvp-tasks-5.1-5.4/live-acceptance-result.json'
  'PASS: real DeepSeek + real Ollama + Milvus; alias 318, follow-up 258/2, refund field explanation.'
} finally { $null=Sql "DELETE FROM orders WHERE order_number='$number';" }

