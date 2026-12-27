param(
    [string]$BaseUrl = "http://localhost:8084",
    [string]$Output = "target/load-fixtures.json",
    [string]$DatabaseContainer = "tomato-load-db",
    [ValidateRange(1,100)][int]$Riders = 4
)
$ErrorActionPreference = "Stop"
foreach ($name in @("TOMATO_LOAD_CUSTOMER_PASSWORD", "TOMATO_LOAD_RESTAURANT_PASSWORD",
        "TOMATO_LOAD_RIDER_PASSWORD", "TOMATO_LOAD_ADMIN_PASSWORD")) {
    if (-not [Environment]::GetEnvironmentVariable($name)) { throw "$name must be set in the process environment" }
}
$customerPassword = $env:TOMATO_LOAD_CUSTOMER_PASSWORD
$restaurantPassword = $env:TOMATO_LOAD_RESTAURANT_PASSWORD
$riderPassword = $env:TOMATO_LOAD_RIDER_PASSWORD
$adminPassword = $env:TOMATO_LOAD_ADMIN_PASSWORD
$suffix = [guid]::NewGuid().ToString("N")
function Register-Customer([string]$email, [string]$password) {
    $body = @{ email = $email; password = $password; role = "CUSTOMER" } | ConvertTo-Json -Compress
    Invoke-RestMethod -Uri "$BaseUrl/api/auth/register" -Method Post -ContentType "application/json" -Body $body
}
function Login([string]$email, [string]$password) {
    $body = @{ email = $email; password = $password } | ConvertTo-Json -Compress
    (Invoke-RestMethod -Uri "$BaseUrl/api/auth/login" -Method Post -ContentType "application/json" -Body $body).accessToken
}
$customer = Register-Customer "load-customer-$suffix@example.invalid" $customerPassword
$restaurant = Register-Customer "load-restaurant-$suffix@example.invalid" $restaurantPassword
$admin = Register-Customer "load-admin-$suffix@example.invalid" $adminPassword
$riderUsers = @()
for ($i = 0; $i -lt $Riders; $i++) { $riderUsers += Register-Customer "load-rider-$i-$suffix@example.invalid" $riderPassword }
$restaurantId = [guid]$restaurant.id
$adminId = [guid]$admin.id
$riderIds = @($riderUsers | ForEach-Object { [guid]$_.id })
$sql = "UPDATE users SET role='RESTAURANT' WHERE id='$restaurantId'; UPDATE users SET role='ADMIN' WHERE id='$adminId';"
foreach ($rid in $riderIds) { $sql += " UPDATE users SET role='RIDER' WHERE id='$rid';" }
$sql += " INSERT INTO restaurants(id,name,location,available) VALUES('$restaurantId','Isolated load fixture',ST_SetSRID(ST_MakePoint(-122.0,37.0),4326)::geography,true);"
foreach ($rid in $riderIds) { $sql += " INSERT INTO riders(id,capacity,last_seen_at,location) VALUES('$rid',10000,now(),ST_SetSRID(ST_MakePoint(-122.001,37.001),4326)::geography);" }
& docker exec $DatabaseContainer psql -U tomato -d tomato -v ON_ERROR_STOP=1 -c $sql | Out-Null
if ($LASTEXITCODE -ne 0) { throw "Failed to promote isolated load fixtures in disposable database" }
$restaurantToken = Login $restaurant.email $restaurantPassword
$menuBody = @{ name = "Synthetic load item"; price = 4.25; active = $true } | ConvertTo-Json -Compress
$menu = Invoke-RestMethod -Uri "$BaseUrl/api/restaurants/$restaurantId/menu" -Method Post `
    -Headers @{ Authorization = "Bearer $restaurantToken" } -ContentType "application/json" -Body $menuBody
$fixtures = [ordered]@{
    customer_email = $customer.email
    restaurant_email = $restaurant.email
    admin_email = $admin.email
    rider_emails = @($riderUsers | ForEach-Object { $_.email })
    rider_ids = @($riderIds | ForEach-Object { $_.ToString() })
    restaurant_id = $restaurantId.ToString()
    menu_item_id = $menu.id
    created_at_utc = [DateTime]::UtcNow.ToString("o")
}
$parent = Split-Path $Output -Parent
if ($parent -and -not (Test-Path $parent)) { New-Item -ItemType Directory -Path $parent | Out-Null }
$fixtures | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $Output -Encoding utf8
"fixture_file=$Output riders=$Riders menu_created=true secrets_written=false"
