param([string]$ImageTag = ('tomato-live:offline-verify-' + [guid]::NewGuid().ToString('N')))

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (!(Test-Path (Join-Path $root '.m2/repository'))) {
    throw 'The project-local Maven repository is required for the offline build.'
}

# This is the business verification selection, not the complete Maven suite.
$tests = 'DispatchPolicyTest,DispatchWorkerTest,OutboxPublisherTest,OfferExpirySchedulerTest,ConcurrentUpdateResponseTest,OrderStatusTest,OrderCancellationTest,OrderPricingTest,OrderRequestFingerprintTest,OrderServiceIdempotencyTest,RiderAvailabilityTest,RiderLocationValidationTest,RestaurantProfileValidationTest,SupportServiceTest,OpenAiDelayClassifierTest,SupportProviderRetryTest,EtaServiceTest,TrackingSnapshotTest,TrackingPublicationTest,StreamCapacityTest,RetentionMaintenanceTest,BoundedRetryTest,OpenApiDocumentationTest,OrderTransitionErrorTest,RequestTraceFilterTest'
Push-Location $root
try {
    Write-Output "Building local image $ImageTag with selected business tests."
    & docker build --no-cache --network=none --pull=false `
        --build-context 'maven-cache=.m2/repository' --build-arg "MAVEN_TESTS=$tests" `
        -f Dockerfile.offline -t $ImageTag .
    if ($LASTEXITCODE -ne 0) { throw "Docker build failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}
