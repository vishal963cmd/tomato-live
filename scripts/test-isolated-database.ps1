param([switch]$DispatchWorkloadOnly, [switch]$CoreBusinessOnly, [switch]$DispatchPolicyOnly, [switch]$BrokerOnly, [switch]$EtaOnly, [switch]$StartupOnly, [switch]$ShutdownOnly, [switch]$InFlightOnly, [switch]$CapacityDbOnly, [switch]$ObserveOnly, [switch]$DispatchShutdownOnly, [switch]$BusinessOnly, [switch]$WorkflowOnly, [switch]$DispatchPlanOnly, [switch]$CapacitySqlOnly, [ValidateSet('A','B','both')][string]$WorkflowScenario = 'both', [string]$ApplicationJar = 'target/release-verification/tomato-live-1.0.0-SNAPSHOT.jar', [string]$ApplicationImage = '')
$ErrorActionPreference = 'Stop'
$suffix = [guid]::NewGuid().ToString('N')
$postgres = $null
$rabbit = $null
$redis = $null
$application = $null
$appContainer = $null
$network = $null
$brokerPaused = $false
$saved = @{}
$variables = @('TOMATO_TEST_DISPATCH_WORKLOAD','POSTGRES_PASSWORD','RABBITMQ_DEFAULT_USER','RABBITMQ_DEFAULT_PASS',
    'TOMATO_TEST_JDBC_URL','TOMATO_TEST_DB_USER','TOMATO_TEST_DB_PASSWORD',
    'TOMATO_TEST_RABBIT_HOST','TOMATO_TEST_RABBIT_PORT','TOMATO_TEST_RABBIT_USER','TOMATO_TEST_RABBIT_PASSWORD','TOMATO_TEST_ISOLATED_BROKER',
    'DATABASE_URL','DATABASE_USERNAME','SPRING_DATASOURCE_PASSWORD','RABBITMQ_HOST','RABBITMQ_PORT','RABBITMQ_USERNAME','EVAL_ENABLED',
    'RABBITMQ_PASSWORD','REDIS_HOST','REDIS_PORT','PORT','JWT_SECRET','PAYMENT_WEBHOOK_SECRET','TOMATO_TEST_CAPACITY_DB','TOMATO_TEST_REDIS_PORT','TOMATO_TEST_DISPATCH_PLAN')
foreach ($name in $variables) { $saved[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
try {
    $env:POSTGRES_PASSWORD = [guid]::NewGuid().ToString('N')
    $env:RABBITMQ_DEFAULT_USER = 'tomato_test'
    $env:RABBITMQ_DEFAULT_PASS = [guid]::NewGuid().ToString('N')
    if (!$BrokerOnly) {
    $postgres = (& docker run --rm -d --name "tomato-test-pg-$suffix" --tmpfs /var/lib/postgresql/data -p '127.0.0.1::5432' -e POSTGRES_PASSWORD -e POSTGRES_USER=tomato_test -e POSTGRES_DB=tomato_test postgis/postgis:16-3.4).Trim()
    if ($LASTEXITCODE -ne 0 -or !$postgres) { throw 'PostGIS container failed to start' }
    }
    $rabbit = (& docker run --rm -d --name "tomato-test-rabbit-$suffix" --tmpfs '/var/lib/rabbitmq:rw,uid=100,gid=101,mode=0700' -p '127.0.0.1::5672' -e RABBITMQ_DEFAULT_USER -e RABBITMQ_DEFAULT_PASS rabbitmq:4-management-alpine).Trim()
    if ($LASTEXITCODE -ne 0 -or !$rabbit) { throw 'RabbitMQ container failed to start' }
    if (!$BrokerOnly) {
    $ready = $false
    for ($i=0; $i -lt 90; $i++) {
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        & docker exec $postgres pg_isready -U tomato_test -d tomato_test *> $null
        $code = $LASTEXITCODE
        $ErrorActionPreference = $prevEap
        if ($code -eq 0) { $ready = $true; break }
        Start-Sleep -Seconds 1
    }
    if (!$ready) { throw 'PostGIS readiness timed out' }
    }
    $ready = $false
    for ($i=0; $i -lt 90; $i++) {
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        & docker exec --user rabbitmq $rabbit rabbitmq-diagnostics -q ping *> $null
        $code = $LASTEXITCODE
        $ErrorActionPreference = $prevEap
        if ($code -eq 0) { $ready = $true; break }
        Start-Sleep -Seconds 1
    }
    if (!$ready) { throw 'RabbitMQ readiness timed out' }
    if (!$BrokerOnly) {
    $pgPort = ((& docker port $postgres 5432/tcp) -split ':')[-1].Trim()
    $env:TOMATO_TEST_JDBC_URL = "jdbc:postgresql://127.0.0.1:${pgPort}/tomato_test"
    $env:TOMATO_TEST_DB_USER = 'tomato_test'
    $env:TOMATO_TEST_DB_PASSWORD = $env:POSTGRES_PASSWORD
    }
    $rabbitPort = ((& docker port $rabbit 5672/tcp) -split ':')[-1].Trim()
    $env:TOMATO_TEST_RABBIT_HOST = '127.0.0.1'
    $env:TOMATO_TEST_RABBIT_PORT = $rabbitPort
    $env:TOMATO_TEST_RABBIT_USER = $env:RABBITMQ_DEFAULT_USER
    $env:TOMATO_TEST_RABBIT_PASSWORD = $env:RABBITMQ_DEFAULT_PASS
    $env:TOMATO_TEST_ISOLATED_BROKER = '1'
    Write-Output 'Isolated test services are ready.'
    if ($CapacitySqlOnly -or $BusinessOnly) {
        & python scripts/tests/check-capacity-sql.py --container "tomato-test-pg-$suffix"
        if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL capacity query check failed' }
        if ($CapacitySqlOnly) { exit 0 }
    }
    if ($BusinessOnly -or $CoreBusinessOnly -or $DispatchWorkloadOnly) {
        $redis = (& docker run --rm -d --name "tomato-test-redis-$suffix" --tmpfs /data -p '127.0.0.1::6379' redis:7.4-alpine).Trim()
        if ($LASTEXITCODE -ne 0 -or !$redis) { throw 'Redis container failed to start' }
        $env:TOMATO_TEST_REDIS_PORT = ((& docker port $redis 6379/tcp) -split ':')[-1].Trim()
    }
    if ($ShutdownOnly -or $InFlightOnly -or $ObserveOnly -or $DispatchShutdownOnly -or $WorkflowOnly -or ($StartupOnly -and $ApplicationImage)) {
        $redis = (& docker run --rm -d --name "tomato-test-redis-$suffix" --tmpfs /data redis:7.4-alpine).Trim()
        if ($LASTEXITCODE -ne 0 -or !$redis) { throw 'Redis container failed to start' }
        $network = (& docker network create "tomato-test-net-$suffix").Trim()
        if ($LASTEXITCODE -ne 0 -or !$network) { throw 'Isolated network creation failed' }
        foreach ($entry in @(@($postgres,'postgres'), @($rabbit,'rabbit'), @($redis,'redis'))) {
            & docker network connect --alias $entry[1] $network $entry[0]
            if ($LASTEXITCODE -ne 0) { throw 'Isolated network connection failed' }
        }
        $env:DATABASE_URL = 'jdbc:postgresql://postgres:5432/tomato_test'
        $env:DATABASE_USERNAME = $env:TOMATO_TEST_DB_USER
        $env:SPRING_DATASOURCE_PASSWORD = $env:TOMATO_TEST_DB_PASSWORD
        $env:RABBITMQ_HOST = 'rabbit'
        $env:RABBITMQ_PORT = '5672'
        $env:RABBITMQ_USERNAME = $env:TOMATO_TEST_RABBIT_USER
        $env:RABBITMQ_PASSWORD = $env:TOMATO_TEST_RABBIT_PASSWORD
        $env:REDIS_HOST = 'redis'
        $env:REDIS_PORT = '6379'
        $env:PORT = '8080'
        $env:JWT_SECRET = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
        $env:PAYMENT_WEBHOOK_SECRET = [guid]::NewGuid().ToString('N')
        $env:EVAL_ENABLED = if ($WorkflowOnly) { 'true' } else { 'false' }
        $dockerArgs = @('run','-d','--name',"tomato-test-app-$suffix",'--network',$network,
            '-p','127.0.0.1::8080',
            '-e','DATABASE_URL','-e','DATABASE_USERNAME','-e','SPRING_DATASOURCE_PASSWORD',
            '-e','RABBITMQ_HOST','-e','RABBITMQ_PORT','-e','RABBITMQ_USERNAME','-e','RABBITMQ_PASSWORD',
            '-e','REDIS_HOST','-e','REDIS_PORT','-e','PORT','-e','JWT_SECRET','-e','PAYMENT_WEBHOOK_SECRET','-e','EVAL_ENABLED')
        if ($ApplicationImage) {
            $dockerArgs += @('-e','SPRING_PROFILES_ACTIVE=prod',$ApplicationImage)
        } else {
            $jar = (Resolve-Path $ApplicationJar).Path
            $dockerArgs += @('--mount',"type=bind,source=$jar,target=/app/app.jar,readonly",
                '--entrypoint','java','maven:3.9.12-eclipse-temurin-21','-jar','/app/app.jar')
        }
        $appContainer = (& docker @dockerArgs).Trim()
        if ($LASTEXITCODE -ne 0 -or !$appContainer) { throw 'Isolated application container failed to start' }
        $appPort = ((& docker port $appContainer 8080/tcp) -split ':')[-1].Trim()
        $healthy = $false
        for ($i=0; $i -lt 90; $i++) {
            try {
                $health = Invoke-RestMethod "http://127.0.0.1:$appPort/actuator/health" -TimeoutSec 2
                if ($health.status -eq 'UP') { $healthy = $true; break }
            } catch { }
            Start-Sleep -Seconds 1
        }
        if (!$healthy) { throw 'Isolated application health timed out' }
        foreach ($path in @('/docs','/v3/api-docs')) {
            $response = Invoke-WebRequest "http://127.0.0.1:$appPort$path" -UseBasicParsing -TimeoutSec 10
            Write-Output "Isolated application $path HTTP $($response.StatusCode)."
        }
        if ($StartupOnly -and $ApplicationImage) {
            $startupLogs = (& docker logs $appContainer 2>&1) -join "`n"
            $migrations = $startupLogs -match 'Successfully applied (\d+) migrations'
            $migrationCount = if ($migrations) { $Matches[1] } else { 'unconfirmed' }
            $started = $startupLogs -match 'Started TomatoLiveApplication'
            Write-Output "Isolated image health HTTP 200, status UP; migrations applied: $migrationCount; startup logged: $started."
            if (!$migrations -or !$started) { throw 'Image startup or migration completion was not logged' }
            exit 0
        }
        if ($WorkflowOnly) {
            & docker exec $postgres pg_isready -U tomato_test -d tomato_test *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Disposable PostgreSQL readiness check failed' }
            $redisPing = (& docker exec $redis redis-cli ping).Trim()
            if ($LASTEXITCODE -ne 0 -or $redisPing -ne 'PONG') { throw 'Disposable Redis readiness check failed' }
            & docker exec --user rabbitmq $rabbit rabbitmq-diagnostics -q ping *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Disposable RabbitMQ readiness check failed' }
            Write-Output 'Disposable PostgreSQL, Redis and RabbitMQ readiness checks passed.'
            & python scripts/load/sample-resources.py --app "tomato-test-app-$suffix" `
                --db "tomato-test-pg-$suffix" --redis "tomato-test-redis-$suffix" `
                --rabbit "tomato-test-rabbit-$suffix" --url "http://127.0.0.1:$appPort" `
                --db-user tomato_test --db-name tomato_test --samples 1 --output target/load-preflight.json
            if ($LASTEXITCODE -ne 0) { throw 'Load preflight resource sampling failed' }
            & python scripts/load/verify-workflow.py --base-url "http://127.0.0.1:$appPort" --database-container "tomato-test-pg-$suffix" --rabbit-container "tomato-test-rabbit-$suffix" --redis-container "tomato-test-redis-$suffix" --app-container "tomato-test-app-$suffix" --scenario $WorkflowScenario
            if ($LASTEXITCODE -ne 0) {
                $workflowExit = $LASTEXITCODE
                throw "Isolated workflow verification failed with exit code $workflowExit"
            }
        }
        if ($ObserveOnly) {
            & python scripts/load/sample-resources.py --app "tomato-test-app-$suffix" --db "tomato-test-pg-$suffix" `
                --redis "tomato-test-redis-$suffix" --rabbit "tomato-test-rabbit-$suffix" `
                --url "http://127.0.0.1:$appPort" --db-user tomato_test --db-name tomato_test `
                --samples 3 --interval 1 --output target/resource-sample.json
            if ($LASTEXITCODE -ne 0) { throw 'Resource sampling failed' }
            exit 0
        }
        if ($DispatchShutdownOnly) {
            $customer = [guid]::NewGuid().ToString()
            $restaurant = [guid]::NewGuid().ToString()
            $rider = [guid]::NewGuid().ToString()
            $order = [guid]::NewGuid().ToString()
            $event = [guid]::NewGuid().ToString()
            $sql = @"
insert into users(id,email,password_hash,role) values
('$customer','$customer@test.invalid','fixture','CUSTOMER'),
('$restaurant','$restaurant@test.invalid','fixture','RESTAURANT'),
('$rider','$rider@test.invalid','fixture','RIDER');
insert into customers(id) values('$customer');
insert into restaurants(id,name,location,available) values
('$restaurant','fixture',ST_SetSRID(ST_MakePoint(0,0),4326)::geography,true);
insert into riders(id,capacity,last_seen_at,location) values
('$rider',1,now(),ST_SetSRID(ST_MakePoint(0.0001,0),4326)::geography);
insert into orders(id,customer_id,restaurant_id,status,total) values
('$order','$customer','$restaurant','READY',1);
"@
            & docker exec $postgres psql -U tomato_test -d tomato_test -v ON_ERROR_STOP=1 -c $sql *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Dispatch fixture failed' }
            & docker exec -d $postgres psql -U tomato_test -d tomato_test -v ON_ERROR_STOP=1 -c "begin; select id from orders where id='$order' for update; select pg_sleep(20); commit;" *> $null
            $holding = $false
            for ($i=0; $i -lt 40; $i++) {
                $value = (& docker exec $postgres psql -U tomato_test -d tomato_test -tAc "select count(*) from pg_stat_activity where wait_event='PgSleep'").Trim()
                if ($value -ne '0') { $holding = $true; break }
                Start-Sleep -Milliseconds 100
            }
            if (!$holding) { throw 'Order fixture lock not acquired' }
            & docker exec $postgres psql -U tomato_test -d tomato_test -v ON_ERROR_STOP=1 -c "insert into outbox_events(id,aggregate_id,event_type,payload) values('$event','$order','ORDER_READY','{}'::jsonb)" *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Dispatch event fixture failed' }
            $blocked = $false
            for ($i=0; $i -lt 100; $i++) {
                $value = (& docker exec $postgres psql -U tomato_test -d tomato_test -tAc "select count(*) from pg_stat_activity where wait_event_type='Lock' and query ilike '%from orders%for update%'").Trim()
                if ($value -ne '0') { $blocked = $true; break }
                Start-Sleep -Milliseconds 100
            }
            if (!$blocked) { throw 'Dispatch consumer did not reach the locked order' }
            & docker stop --time 35 $appContainer *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Dispatch application stop failed' }
            & docker start $appContainer *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Dispatch application restart failed' }
            $recovered = $false
            for ($i=0; $i -lt 90; $i++) {
                $count = (& docker exec $postgres psql -U tomato_test -d tomato_test -tAc "select count(*) from dispatch_offers where order_id='$order'").Trim()
                if ($count -eq '1') { $recovered = $true; break }
                Start-Sleep -Seconds 1
            }
            if (!$recovered) { throw 'Dispatch offer did not recover after restart' }
            Start-Sleep -Seconds 2
            $count = (& docker exec $postgres psql -U tomato_test -d tomato_test -tAc "select count(*) from dispatch_offers where order_id='$order'").Trim()
            if ($count -ne '1') { throw 'Duplicate dispatch offers observed after recovery' }
            Write-Output 'Observed blocked dispatch transaction, SIGTERM, restart and one recovered offer.'
        }
        if ($InFlightOnly) {
            $eventId = [guid]::NewGuid().ToString()
            $aggregateId = [guid]::NewGuid().ToString()
            & docker pause $rabbit *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Disposable broker pause failed' }
            $brokerPaused = $true
            $sql = "insert into outbox_events(id,aggregate_id,event_type,payload) values('$eventId','$aggregateId','ORDER_READY','{}'::jsonb)"
            & docker exec $postgres psql -U tomato_test -d tomato_test -v ON_ERROR_STOP=1 -c $sql *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Disposable outbox fixture insert failed' }
            $locked = $false
            for ($i=0; $i -lt 40; $i++) {
                $probe = (& docker exec $postgres psql -U tomato_test -d tomato_test -tAc "select count(*) from (select id from outbox_events where id='$eventId' for update skip locked) x").Trim()
                if ($probe -eq '0') { $locked = $true; break }
                Start-Sleep -Milliseconds 100
            }
            if (!$locked) { throw 'Did not observe the outbox row locked during publication' }
            & docker stop --time 35 $appContainer *> $null
            if ($LASTEXITCODE -ne 0) { throw 'In-flight application stop failed' }
            & docker unpause $rabbit *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Disposable broker unpause failed' }
            $brokerPaused = $false
            & docker start $appContainer *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Disposable application restart failed' }
            $published = $false
            for ($i=0; $i -lt 90; $i++) {
                $status = (& docker exec $postgres psql -U tomato_test -d tomato_test -tAc "select status from outbox_events where id='$eventId'").Trim()
                if ($status -eq 'PUBLISHED') { $published = $true; break }
                Start-Sleep -Seconds 1
            }
            if (!$published) { throw 'Pending outbox event did not recover after restart' }
            Write-Output 'Observed in-flight outbox lock, SIGTERM, restart and confirmed publication.'
        }
        & docker stop --time 35 $appContainer *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Application stop failed' }
        $state = (& docker inspect --format '{{.State.Status}} {{.State.ExitCode}}' $appContainer).Trim()
        $shutdown = [bool](& docker logs $appContainer 2>&1 | Select-String -Pattern 'Graceful shutdown complete' -Quiet)
        Write-Output "Isolated application state $state; graceful shutdown completion logged $shutdown."
        if (!$shutdown) { throw 'Graceful shutdown completion was not observed' }
        exit 0
    }
    if ($StartupOnly) {
        $redis = (& docker run --rm -d --name "tomato-test-redis-$suffix" --tmpfs /data -p '127.0.0.1::6379' redis:7.4-alpine).Trim()
        if ($LASTEXITCODE -ne 0 -or !$redis) { throw 'Redis container failed to start' }
        $redisPort = ((& docker port $redis 6379/tcp) -split ':')[-1].Trim()
        $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
        $listener.Start()
        $port = $listener.LocalEndpoint.Port
        $listener.Stop()
        $jar = (Resolve-Path $ApplicationJar).Path
        $start = [System.Diagnostics.ProcessStartInfo]::new('java')
        $start.ArgumentList.Add('-jar')
        $start.ArgumentList.Add($jar)
        $start.UseShellExecute = $false
        $start.CreateNoWindow = $true
        $start.RedirectStandardOutput = $true
        $start.RedirectStandardError = $true
        $start.Environment['DATABASE_URL'] = $env:TOMATO_TEST_JDBC_URL
        $start.Environment['DATABASE_USERNAME'] = $env:TOMATO_TEST_DB_USER
        $start.Environment['SPRING_DATASOURCE_PASSWORD'] = $env:TOMATO_TEST_DB_PASSWORD
        $start.Environment['RABBITMQ_HOST'] = '127.0.0.1'
        $start.Environment['RABBITMQ_PORT'] = $rabbitPort
        $start.Environment['RABBITMQ_USERNAME'] = $env:TOMATO_TEST_RABBIT_USER
        $start.Environment['RABBITMQ_PASSWORD'] = $env:TOMATO_TEST_RABBIT_PASSWORD
        $start.Environment['REDIS_HOST'] = '127.0.0.1'
        $start.Environment['REDIS_PORT'] = $redisPort
        $start.Environment['PORT'] = [string]$port
        $start.Environment['SPRING_PROFILES_ACTIVE'] = 'default'
        $start.Environment['JWT_SECRET'] = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
        $start.Environment['PAYMENT_WEBHOOK_SECRET'] = [guid]::NewGuid().ToString('N')
        $application = [System.Diagnostics.Process]::Start($start)
        $stdout = $application.StandardOutput.ReadToEndAsync()
        $stderr = $application.StandardError.ReadToEndAsync()
        $healthy = $false
        for ($i=0; $i -lt 90; $i++) {
            if ($application.HasExited) { throw "Application exited during startup with code $($application.ExitCode)" }
            try {
                $health = Invoke-RestMethod "http://127.0.0.1:$port/actuator/health" -TimeoutSec 2
                if ($health.status -eq 'UP') { $healthy = $true; break }
            } catch { }
            Start-Sleep -Seconds 1
        }
        if (!$healthy) { throw 'Application health did not reach UP within the startup window' }
        Write-Output "Application health HTTP 200, status UP, isolated port $port."
        foreach ($path in @('/docs', '/v3/api-docs')) {
            $response = Invoke-WebRequest "http://127.0.0.1:$port$path" -UseBasicParsing -TimeoutSec 10
            if ($response.StatusCode -ne 200) { throw "Unexpected $path response" }
            Write-Output "Application $path HTTP 200."
        }
        exit 0
    }
    if ($CapacityDbOnly) { $env:TOMATO_TEST_CAPACITY_DB = '1' }
    if ($DispatchPlanOnly) { $env:TOMATO_TEST_DISPATCH_PLAN = '1' }
    if ($DispatchWorkloadOnly) { $env:TOMATO_TEST_DISPATCH_WORKLOAD = '1' }
    $tests = if ($DispatchWorkloadOnly) { 'DispatchWorkloadPostgresIntegrationTest' } elseif ($CoreBusinessOnly) { 'OrderIdempotencyPostgresIntegrationTest,DispatchConcurrencyPostgresIntegrationTest,OutboxReliabilityPostgresIntegrationTest,DeliveryEtaPostgresIntegrationTest,DispatchBrokerIntegrationTest,RiderLocationPostgresIntegrationTest,RestaurantProfilePostgresIntegrationTest,SupportOrderPostgresIntegrationTest,TrackingSnapshotPostgresIntegrationTest,DispatchPolicyPostgresIntegrationTest,PhonePePostgresIntegrationTest' } elseif ($DispatchPolicyOnly) { 'DispatchPolicyPostgresIntegrationTest' } elseif ($DispatchPlanOnly) { 'DispatchRecoveryPlanPostgresTest' } elseif ($BusinessOnly -or $CoreBusinessOnly) { 'PostgreSqlMigrationSchemaIntegrationTest,OrderIdempotencyPostgresIntegrationTest,DispatchConcurrencyPostgresIntegrationTest,OutboxReliabilityPostgresIntegrationTest,DeliveryEtaPostgresIntegrationTest,PaymentWebhookPostgresIntegrationTest,DispatchBrokerIntegrationTest,RiderLocationPostgresIntegrationTest,RestaurantProfilePostgresIntegrationTest,SupportOrderPostgresIntegrationTest' } elseif ($CapacityDbOnly) { 'OrderHistoryCapacityPostgresTest' } elseif ($EtaOnly) { 'DeliveryEtaPostgresIntegrationTest,TrackingSnapshotPostgresIntegrationTest' } elseif ($BrokerOnly) { 'DispatchBrokerIntegrationTest' } else { 'PostgreSqlMigrationSchemaIntegrationTest,OrderIdempotencyPostgresIntegrationTest,DispatchConcurrencyPostgresIntegrationTest,OutboxReliabilityPostgresIntegrationTest' }
    & mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output "-Dtest=$tests" test
    if ($LASTEXITCODE -ne 0) { throw "Integration tests failed with exit code $LASTEXITCODE" }
} finally {
    if ($brokerPaused -and $rabbit) { & docker unpause $rabbit *> $null }
    if ($appContainer) {
        & docker stop --time 35 $appContainer *> $null
        & docker rm $appContainer *> $null
    }
    # This process was started by this invocation, never an existing application.
    if ($application -and !$application.HasExited) {
        $application.Kill()
        $application.WaitForExit()
    }
    if ($redis) { & docker stop $redis *> $null }
    # Stop only the disposable containers created by this invocation.
    if ($rabbit) { & docker stop $rabbit *> $null }
    if ($postgres) { & docker stop $postgres *> $null }
    if ($network) { & docker network rm $network *> $null }
    foreach ($name in $variables) { [Environment]::SetEnvironmentVariable($name, $saved[$name], 'Process') }
}
