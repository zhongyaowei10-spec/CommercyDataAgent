param(
    [string] $ProjectName = 'commerce-dataagent-task2-final-test',
    [ValidateSet('checkout', 'stock', 'payment', 'fulfillment', 'all')][string] $Stage = 'all'
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/pg-smoke-support.ps1"
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    $mappedPort = docker compose -p $ProjectName port app 8080
    if ($LASTEXITCODE -ne 0 -or $mappedPort -notmatch '^127\.0\.0\.1:\d+$') {
        throw 'Start the isolated Compose project before running these tests.'
    }
    $base = "http://$mappedPort"

    function Assert-Value($actual, $expected, [string] $label) {
        if ($actual -ne $expected) { throw "$label expected [$expected], got [$actual]" }
    }

    function Sign-In([string] $username) {
        $csrf = Invoke-RestMethod "$base/api/auth/csrf" -SessionVariable browser -TimeoutSec 10
        $login = Invoke-WebRequest "$base/api/auth/login" -Method Post -WebSession $browser `
            -Body @{ username = $username; password = 'CommerceDemo123!' } `
            -Headers @{ $csrf.headerName = $csrf.token } -TimeoutSec 10
        Assert-Value $login.StatusCode 204 "$username login"
        $browser
    }

    function Read-Json($content) {
        if ($content -is [byte[]]) { $content = [Text.Encoding]::UTF8.GetString($content) }
        if ($content) { ConvertFrom-Json -InputObject $content -NoEnumerate }
    }

    function Get-Trade($browser, [string] $path, [int] $status = 200) {
        $result = Invoke-WebRequest "$base$path" -WebSession $browser -SkipHttpErrorCheck -TimeoutSec 10
        Assert-Value $result.StatusCode $status $path
        Read-Json $result.Content
    }

    function Post-Trade($browser, [string] $path, $body, [int] $status = 200) {
        $csrf = Invoke-RestMethod "$base/api/auth/csrf" -WebSession $browser -TimeoutSec 10
        $result = Invoke-WebRequest "$base$path" -Method Post -WebSession $browser -SkipHttpErrorCheck `
            -ContentType 'application/json; charset=utf-8' -Body (ConvertTo-Json -InputObject $body -Depth 6) `
            -Headers @{ $csrf.headerName = $csrf.token } -TimeoutSec 15
        Assert-Value $result.StatusCode $status $path
        Read-Json $result.Content
    }

    function Invoke-TestSql([string] $sql) {
        if ($ProjectName -notmatch '-test$') {
            throw 'Stock and event fixtures require an isolated Compose project ending in -test.'
        }
        $result = Invoke-PgSmokeSql $ProjectName $sql
        if ($LASTEXITCODE -ne 0) { throw 'PG fixture or assertion query failed.' }
        $result
    }

    function Invoke-PostRace($requests) {
        $gate = [System.Threading.Barrier]::new($requests.Count)
        try {
            $requests | ForEach-Object -ThrottleLimit 2 -Parallel {
                $barrier = $using:gate
                $baseUrl = $using:base
                $csrf = Invoke-RestMethod "$baseUrl/api/auth/csrf" -WebSession $_.browser -TimeoutSec 10
                if (!$barrier.SignalAndWait([TimeSpan]::FromSeconds(10))) {
                    throw 'Both HTTP requests did not reach the start barrier.'
                }
                $response = Invoke-WebRequest "$baseUrl$($_.path)" -Method Post -WebSession $_.browser `
                    -ContentType 'application/json; charset=utf-8' -Body (ConvertTo-Json -InputObject $_.body -Depth 6) `
                    -Headers @{ $csrf.headerName = $csrf.token } -SkipHttpErrorCheck -TimeoutSec 15
                $content = $response.Content
                if ($content -is [byte[]]) { $content = [Text.Encoding]::UTF8.GetString($content) }
                [pscustomobject] @{ status = $response.StatusCode; body = ($content | ConvertFrom-Json); label = $_.label }
            }
        }
        finally {
            $gate.Dispose()
        }
    }

    function New-TestSku([int] $quantity, [int] $price = 129) {
        $code = "TEST-$([guid]::NewGuid().ToString('N'))"
        [long](Invoke-TestSql "INSERT INTO skus (sku_code, category_id, name, unit_price, stock_quantity, product_id) VALUES ('$code', 1, '$code', $price, $quantity, 1) RETURNING id;")
    }

    function Remove-TestSkus($ids) {
        $idList = $ids -join ','
        # 新交易流水有不可级联外键，夹具按明确SKU/订单范围逆序清理。
        $orderScope="SELECT order_id FROM order_items WHERE sku_id IN ($idList)"
        $null = Invoke-TestSql "BEGIN; DELETE FROM refund_attempts WHERE order_id IN ($orderScope); DELETE FROM payment_attempts WHERE order_id IN ($orderScope); DELETE FROM order_status_history WHERE order_id IN ($orderScope); DELETE FROM inventory_movements WHERE order_id IN ($orderScope) OR sku_id IN ($idList); DELETE FROM orders WHERE id IN ($orderScope); DELETE FROM skus WHERE id IN ($idList); COMMIT;"
    }

    $customer = Sign-In 'customer-a'
    $otherCustomer = Sign-In 'customer-b'
    $address = @{ recipient = '验收顾客'; phone = '13800000000'; street = '测试路 12 号' }
    $sampleItems = @(@{ skuId = 1; quantity = 2; unitPrice = 129 }, @{ skuId = 2; quantity = 1; unitPrice = 60 })

    if ($Stage -in @('checkout', 'all')) {
        $catalog = Get-Trade $customer '/api/customer/catalog'
        Assert-Value ($catalog | Where-Object skuCode -EQ 'HOME-01').categoryName '家居' 'Home category'
        Assert-Value ($catalog | Where-Object skuCode -EQ 'DIGITAL-01').unitPrice 60 'Digital price'
        $order = Post-Trade $customer '/api/customer/orders' @{ address = $address; items = $sampleItems } 201
        Assert-Value $order.status 'PENDING_PAYMENT' 'New order state'
        $detail = Get-Trade $customer "/api/customer/orders/$($order.orderNumber)"
        Assert-Value $detail.totalAmount 318 'Order amount'
        Assert-Value $detail.address.street $address.street 'Address snapshot'
        Assert-Value $detail.items.Count 2 'Distinct order lines'
        Assert-Value ($detail.items | Where-Object skuCode -EQ 'HOME-01').quantity 2 'Home quantity'
        Assert-Value ($detail.items | Where-Object skuCode -EQ 'DIGITAL-01').quantity 1 'Digital quantity'
        Assert-Value ((Get-Trade $customer '/api/customer/orders') | Where-Object orderNumber -EQ $order.orderNumber).status 'PENDING_PAYMENT' 'My orders list'
        $null = Get-Trade $otherCustomer "/api/customer/orders/$($order.orderNumber)" 404
        Assert-Value (Get-Trade $customer '/api/customer/orders/DEMO-ORDER-A').createdAt $null 'Legacy order date is unknown'
        $null = Post-Trade $customer "/api/customer/orders/$($order.orderNumber)/close" $null
        'SHOP-01 passed'
    }

    if ($Stage -in @('stock', 'all')) {
        $first = New-TestSku 3
        $last = New-TestSku 1
        try {
            $one = @{ address = $address; items = @(@{ skuId = $first; quantity = 1; unitPrice = 120 }) }
            $stale = Post-Trade $customer '/api/customer/orders' $one 409
            if ($stale.detail -notmatch '价格') { throw 'Stale price should explain the conflict.' }
            Assert-Value (Invoke-TestSql "SELECT reserved_quantity FROM skus WHERE id=$first;") '0' 'No reservation on stale price'

            $lastOne = @{ address = $address; items = @(@{ skuId = $last; quantity = 1; unitPrice = 129 }) }
            $race = Invoke-PostRace @(
                @{ path = '/api/customer/orders'; body = $lastOne; browser = $customer; label = 'A' },
                @{ path = '/api/customer/orders'; body = $lastOne; browser = $otherCustomer; label = 'B' }
            )
            Assert-Value (($race.status | Sort-Object) -join ',') '201,409' 'Last available item race'
            if (($race | Where-Object status -EQ 409).body.detail -notmatch '库存不足') { throw 'Losing request needs the stock reason.' }
            Assert-Value (Invoke-TestSql "SELECT CONCAT(stock_quantity-reserved_quantity, ',', reserved_quantity) FROM skus WHERE id=$last;") '0,1' 'Last item stock and reservation'
            Assert-Value (Invoke-TestSql "SELECT COUNT(*) FROM order_items WHERE sku_id=$last;") '1' 'Only one committed order'

            $twoItems = @{ address = $address; items = @(
                @{ skuId = $first; quantity = 2; unitPrice = 129 }, @{ skuId = $last; quantity = 1; unitPrice = 129 }
            ) }
            $null = Post-Trade $customer '/api/customer/orders' $twoItems 409
            Assert-Value (Invoke-TestSql "SELECT reserved_quantity FROM skus WHERE id=$first;") '0' 'First SKU reserve rolled back'
            Assert-Value (Invoke-TestSql "SELECT COUNT(*) FROM order_items WHERE sku_id=$first;") '0' 'Failed order created no item'

            $one.items[0].unitPrice = 129
            $one.items[0].quantity = 2
            $order = Post-Trade $customer '/api/customer/orders' $one 201
            $null = Post-Trade $customer "/api/customer/orders/$($order.orderNumber)/pay" $null
            $null = Invoke-TestSql "UPDATE skus SET name='Changed', category_id=2, unit_price=159 WHERE id=$first;"
            $item = (Get-Trade $customer "/api/customer/orders/$($order.orderNumber)").items[0]
            Assert-Value $item.unitPrice 129 'Historical unit price'
            Assert-Value $item.categoryId 1 'Historical category identity'
            Assert-Value $item.categoryName '家居' 'Historical category name'
            Assert-Value $item.lineAmount 258 'Historical category subtotal'
            if ($item.productName -notlike 'TEST-*') { throw 'Historical order should retain the original product name.' }
            'SHOP-02 and SHOP-08 passed'
        }
        finally {
            Remove-TestSkus @($first, $last)
        }
    }

    if ($Stage -in @('payment', 'all')) {
        $homeSku = New-TestSku 8
        $digital = New-TestSku 1 60
        try {
            $paidOrder = Post-Trade $customer '/api/customer/orders' @{ address = $address; items = @(
                @{ skuId = $homeSku; quantity = 2; unitPrice = 129 }, @{ skuId = $digital; quantity = 1; unitPrice = 60 }
            ) } 201
            $path = "/api/customer/orders/$($paidOrder.orderNumber)"
            $paid = Post-Trade $customer "$path/pay" $null
            Assert-Value $paid.status 'PENDING_SHIPMENT' 'Payment advances order'
            Assert-Value (Post-Trade $customer "$path/pay" $null).status 'PENDING_SHIPMENT' 'Duplicate payment is idempotent'
            $null = Post-Trade $otherCustomer "$path/pay" $null 404
            $null = Post-Trade $customer "$path/close" $null 409
            Assert-Value (Invoke-TestSql "SELECT CONCAT(COUNT(*), ',', SUM(e.amount)) FROM order_events e JOIN orders o ON o.id=e.order_id WHERE o.order_number='$($paidOrder.orderNumber)' AND e.event_type='PAYMENT';") '1,318.00' 'One successful ¥318 payment event'
            Assert-Value (Invoke-TestSql "SELECT CONCAT(stock_quantity, ',', reserved_quantity) FROM skus WHERE id=$homeSku;") '6,0' 'Payment consumes stock once'
            Assert-Value (Invoke-TestSql "SELECT CONCAT(stock_quantity, ',', reserved_quantity) FROM skus WHERE id=$digital;") '0,0' 'Payment consumes second SKU'

            $single = @{ address = $address; items = @(@{ skuId = $homeSku; quantity = 6; unitPrice = 129 }) }
            $pending = Post-Trade $customer '/api/customer/orders' $single 201
            $null = Post-Trade $otherCustomer '/api/customer/orders' $single 409
            $closed = Post-Trade $customer "/api/customer/orders/$($pending.orderNumber)/close" $null
            Assert-Value $closed.status 'CLOSED' 'Pending order closed'
            Assert-Value (Invoke-TestSql "SELECT reserved_quantity FROM skus WHERE id=$homeSku;") '0' 'Close releases all reserved units'
            $null = Post-Trade $customer "/api/customer/orders/$($pending.orderNumber)/pay" $null 409
            $pending = Post-Trade $otherCustomer '/api/customer/orders' $single 201

            $otherSession = Sign-In 'customer-b'
            $race = Invoke-PostRace @(
                @{ path = "/api/customer/orders/$($pending.orderNumber)/pay"; body = $null; browser = $otherCustomer; label = 'pay' },
                @{ path = "/api/customer/orders/$($pending.orderNumber)/close"; body = $null; browser = $otherSession; label = 'close' }
            )
            Assert-Value (($race.status | Sort-Object) -join ',') '200,409' 'Payment and close are mutually exclusive'
            $winner = $race | Where-Object status -EQ 200
            $loser = $race | Where-Object status -EQ 409
            Assert-Value $loser.body.orderStatus $winner.body.status 'Conflict returns current order status'
            $expectedStock = if ($winner.label -eq 'pay') { '0,0' } else { '6,0' }
            Assert-Value (Invoke-TestSql "SELECT CONCAT(stock_quantity, ',', reserved_quantity) FROM skus WHERE id=$homeSku;") $expectedStock 'Only the winning stock transition was written'
            'SHOP-03 and SHOP-04 passed'
        }
        finally {
            Remove-TestSkus @($homeSku, $digital)
        }
    }

    if ($Stage -in @('fulfillment', 'all')) {
        $operator = Sign-In 'operator-a'
        $admin = Sign-In 'admin'
        $homeSku = New-TestSku 10
        $digital = New-TestSku 8 60
        try {
            $sample = @{ address = $address; items = @(
                @{ skuId = $homeSku; quantity = 2; unitPrice = 129 }, @{ skuId = $digital; quantity = 1; unitPrice = 60 }
            ) }
            $shipping = Post-Trade $customer '/api/customer/orders' $sample 201
            $deliveryPath = "/api/customer/orders/$($shipping.orderNumber)"
            $shipPath = "/api/admin/fulfillment/orders/$($shipping.orderNumber)/ship"
            $shipment = @{ carrier = '演示物流'; trackingNumber = 'TRACK-1001' }
            $null = Post-Trade $customer "$deliveryPath/pay" $null
            $null = Post-Trade $customer $shipPath $shipment 403
            $null = Post-Trade $customer "$deliveryPath/receive" $null 409
            $shipped = Post-Trade $operator $shipPath $shipment
            Assert-Value $shipped.status 'SHIPPED' 'Operator ships paid order'
            Assert-Value (Get-Trade $customer $deliveryPath).shipment.trackingNumber 'TRACK-1001' 'Customer sees tracking number'
            Assert-Value (Get-Trade $customer $deliveryPath).shipment.carrier '演示物流' 'Customer sees carrier'
            $null = Post-Trade $otherCustomer "$deliveryPath/receive" $null 404
            $null = Post-Trade $customer "$deliveryPath/refund-request" @{ reason = '已发货' } 409
            Assert-Value (Post-Trade $customer "$deliveryPath/receive" $null).status 'COMPLETED' 'Customer confirms delivery'
            'SHOP-05 passed'

            $refundOrder = Post-Trade $customer '/api/customer/orders' $sample 201
            $refundNumber = $refundOrder.orderNumber
            $customerPath = "/api/customer/orders/$refundNumber"
            $operatorPath = "/api/admin/fulfillment/orders/$refundNumber"
            $null = Post-Trade $customer "$customerPath/pay" $null
            $null = Invoke-TestSql "UPDATE order_events e SET occurred_at=CURRENT_TIMESTAMP - INTERVAL '1 day' FROM orders o WHERE o.id=e.order_id AND o.order_number='$refundNumber' AND e.event_type='PAYMENT';"
            $null = Post-Trade $operator "$operatorPath/refund" $null 409
            $null = Post-Trade $otherCustomer "$customerPath/refund-request" @{ reason = '越权申请' } 404
            $firstRequest = Post-Trade $customer "$customerPath/refund-request" @{ reason = '需要核实' }
            $firstRefundId = $firstRequest.refunds[0].id
            $null = Post-Trade $customer "$customerPath/refund-request" @{ reason = '重复申请' } 409
            $rejected = Post-Trade $operator "$operatorPath/refund-review" @{ refundId = $firstRefundId; approved = $false; reason = '资料不足' }
            Assert-Value $rejected.status 'PENDING_SHIPMENT' 'Rejection unblocks fulfillment'
            $secondRequest = Post-Trade $customer "$customerPath/refund-request" @{ reason = '不再需要' }
            $secondRefundId = $secondRequest.refunds[0].id
            $null = Post-Trade $operator "$operatorPath/refund-review" @{ refundId = $firstRefundId; approved = $true } 409
            $null = Post-Trade $operator "$operatorPath/ship" $shipment 409
            $approved = Post-Trade $operator "$operatorPath/refund-review" @{ refundId = $secondRefundId; approved = $true; reason = '核对无误' }
            Assert-Value $approved.status 'REFUND_APPROVED' 'Refund approved'
            $null = Post-Trade $operator "$operatorPath/ship" $shipment 409
            $race = Invoke-PostRace @(
                @{ path = "$operatorPath/refund"; body = $null; browser = $operator; label = 'operator' },
                @{ path = "$operatorPath/refund"; body = $null; browser = $admin; label = 'admin' }
            )
            Assert-Value (($race.status | Sort-Object) -join ',') '200,200' 'Refund result can be retried'
            $detail = Get-Trade $customer $customerPath
            Assert-Value $detail.status 'REFUNDED' 'Customer sees full refund'
            Assert-Value $detail.refunds[0].status 'REFUNDED' 'Latest refund outcome'
            Assert-Value $detail.refunds[1].status 'REJECTED' 'Earlier rejection retained'
            Assert-Value $detail.refunds[0].reviewedBy $null 'Customer view omits operator identity'
            $audit = Get-Trade $operator $operatorPath
            Assert-Value $audit.refunds[0].reviewedBy 'operator-a' 'Reviewer identity'
            Assert-Value $audit.refunds[0].reviewReason '核对无误' 'Reviewer decision reason'
            Assert-Value $audit.refunds[0].refundedAmount 318 'Operator sees successful refund amount'
            if (!$audit.refunds[0].reviewedAt -or !$audit.refunds[0].refundedAt) { throw 'Refund audit needs review and event timestamps.' }
            Assert-Value (Invoke-TestSql "SELECT CONCAT(COUNT(*), ',', SUM(e.amount)) FROM order_events e JOIN orders o ON o.id=e.order_id WHERE o.order_number='$refundNumber' AND e.event_type='REFUND';") '1,318.00' 'Refund event recorded once for ¥318'
            Assert-Value (Invoke-TestSql "SELECT (r.occurred_at AT TIME ZONE 'Asia/Shanghai')::date-(p.occurred_at AT TIME ZONE 'Asia/Shanghai')::date FROM orders o JOIN order_events r ON r.order_id=o.id AND r.event_type='REFUND' JOIN order_events p ON p.order_id=o.id AND p.event_type='PAYMENT' WHERE o.order_number='$refundNumber';") '1' 'Beijing payment and refund dates differ by one day'
            Assert-Value (Invoke-TestSql "SELECT CONCAT(stock_quantity, ',', reserved_quantity) FROM skus WHERE id=$homeSku;") '8,0' 'Refund returns home stock once'
            Assert-Value (Invoke-TestSql "SELECT CONCAT(stock_quantity, ',', reserved_quantity) FROM skus WHERE id=$digital;") '7,0' 'Refund returns digital stock once'
            $contested = Post-Trade $customer '/api/customer/orders' $sample 201
            $contestedCustomer = "/api/customer/orders/$($contested.orderNumber)"
            $contestedOperator = "/api/admin/fulfillment/orders/$($contested.orderNumber)"
            $null = Post-Trade $customer "$contestedCustomer/pay" $null
            $race = Invoke-PostRace @(
                @{ path = "$contestedOperator/ship"; body = $shipment; browser = $operator; label = 'ship' },
                @{ path = "$contestedCustomer/refund-request"; body = @{ reason = '并发申请' }; browser = $customer; label = 'refund request' }
            )
            Assert-Value (($race.status | Sort-Object) -join ',') '200,409' 'Shipment and refund request are mutually exclusive'
            $winner = $race | Where-Object status -EQ 200
            $loser = $race | Where-Object status -EQ 409
            Assert-Value $loser.body.orderStatus $winner.body.status 'Fulfillment conflict returns current state'
            'SHOP-06 and SHOP-07 passed'
        }
        finally {
            Remove-TestSkus @($homeSku, $digital)
        }
    }
}
finally {
    Pop-Location
}
