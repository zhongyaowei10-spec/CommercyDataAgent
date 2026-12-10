param(
    [Parameter(Mandatory, Position=0)][string] $ProjectName,
    [ValidateSet('foundation', 'demo', 'auth', 'all')][string] $Stage = 'all'
)

$ErrorActionPreference = 'Stop'
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    $mappedPort = docker compose -p $ProjectName port app 8080
    if ($LASTEXITCODE -ne 0 -or $mappedPort -notmatch '^127\.0\.0\.1:\d+$') {
        throw "The Compose app is not mapped to a loopback port: $mappedPort"
    }
    $base = "http://$mappedPort"

    function Assert-Value($actual, $expected, [string] $label) {
        if ($actual -ne $expected) { throw "$label expected [$expected], got [$actual]" }
    }

    if ($Stage -in @('foundation', 'all')) {
        $health = Invoke-RestMethod "$base/api/health" -TimeoutSec 10
        Assert-Value $health.mysql 'UP' 'MySQL reachability from app'
        Assert-Value $health.milvus 'UP' 'Milvus reachability from app'

        foreach ($entry in @('/', '/admin/')) {
            $page = Invoke-WebRequest "$base$entry" -TimeoutSec 10
            $path = if ($entry -eq '/') { 'shop' } else { 'admin' }
            if ($page.Content -notmatch ('<script[^>]+src="(/' + $path + '/assets/[^"]+)"')) {
                throw "$entry did not load the $path build"
            }
            $asset = $Matches[1]
            Assert-Value (Invoke-WebRequest "$base$asset" -TimeoutSec 10).StatusCode 200 "$path static asset"
        }
        'Foundation smoke passed'
    }

    if ($Stage -in @('demo', 'all')) {
        $seedCheck = docker compose -p $ProjectName exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -N -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "SELECT COUNT(*) FROM accounts; SELECT COUNT(*) FROM categories; SELECT sku_code, stock_quantity FROM skus ORDER BY sku_code;"'
        if ($LASTEXITCODE -ne 0) { throw 'Could not read demo fixtures' }
        Assert-Value ($seedCheck -join '|') "5|2|DIGITAL-01`t20|HOME-01`t20" 'Deterministic demo fixtures'
        'Demo smoke passed'
    }

    if ($Stage -in @('auth', 'all')) {
        function Sign-In([string] $username) {
            $csrf = Invoke-RestMethod "$base/api/auth/csrf" -SessionVariable browser -TimeoutSec 10
            $body = @{ username = $username; password = 'CommerceDemo123!' }
            $login = Invoke-WebRequest "$base/api/auth/login" -Method Post -Body $body -WebSession $browser `
                -Headers @{ $csrf.headerName = $csrf.token } -TimeoutSec 10
            Assert-Value $login.StatusCode 204 "$username login"
            $browser
        }

        function Check-Status($browser, [string] $path, [int] $expected) {
            $result = Invoke-WebRequest "$base$path" -WebSession $browser -SkipHttpErrorCheck -TimeoutSec 10
            Assert-Value $result.StatusCode $expected $path
        }

        foreach ($account in @{ 'customer-a' = 'CUSTOMER'; 'operator-a' = 'OPERATOR'; 'admin' = 'ADMIN' }.GetEnumerator()) {
            $browser = Sign-In $account.Key
            $session = Invoke-RestMethod "$base/api/auth/session" -WebSession $browser -TimeoutSec 10
            Assert-Value $session.role $account.Value 'Session role'
        }

        $customer = Sign-In 'customer-a'
        $order = Invoke-RestMethod "$base/api/customer/orders/DEMO-ORDER-A" -WebSession $customer -TimeoutSec 10
        Assert-Value $order.orderNumber 'DEMO-ORDER-A' 'Owned order'
        Assert-Value $order.status 'CLOSED' 'Owned order status'
        Assert-Value ([decimal]$order.totalAmount) ([decimal]129) 'Owned order total'
        Check-Status $customer '/api/customer/orders/DEMO-ORDER-B' 404
        Check-Status $customer '/api/admin/analytics/access' 403

        $otherCustomer = Sign-In 'customer-b'
        $otherOrder = Invoke-RestMethod "$base/api/customer/orders/DEMO-ORDER-B" -WebSession $otherCustomer -TimeoutSec 10
        Assert-Value $otherOrder.orderNumber 'DEMO-ORDER-B' 'Second customer owned order'
        Check-Status $otherCustomer '/api/customer/orders/DEMO-ORDER-A' 404

        $operator = Sign-In 'operator-a'
        Check-Status $operator '/api/admin/fulfillment/access' 204
        Check-Status $operator '/api/admin/analytics/access' 204
        Check-Status $operator '/api/admin/knowledge/access' 403

        $administrator = Sign-In 'admin'
        Check-Status $administrator '/api/admin/knowledge/access' 204

        $invalidWrite = Invoke-WebRequest "$base/api/auth/logout" -Method Post -WebSession $administrator `
            -SkipHttpErrorCheck -TimeoutSec 10
        Assert-Value $invalidWrite.StatusCode 403 'Write without CSRF'
        $csrf = Invoke-RestMethod "$base/api/auth/csrf" -WebSession $administrator -TimeoutSec 10
        $logout = Invoke-WebRequest "$base/api/auth/logout" -Method Post -WebSession $administrator `
            -Headers @{ $csrf.headerName = $csrf.token } -TimeoutSec 10
        Assert-Value $logout.StatusCode 204 'Logout with CSRF'
        Check-Status $administrator '/api/auth/session' 401
        'Authorization smoke passed'
    }
}
finally {
    Pop-Location
}
