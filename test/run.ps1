# Compiles and runs every check in test\. Run: powershell -File test\run.ps1   (exit code 1 if anything fails)
$ErrorActionPreference = "Stop"
$jar = "$env:LOCALAPPDATA\Android\Sdk\platforms\android-36\android.jar"
$out = Join-Path $env:TEMP "ac_checks"
Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory $out | Out-Null
# every class except the ones that are screens or services
$src = (Get-ChildItem app\src -Recurse -Filter *.java | Where-Object { $_.Name -notin "MainActivity.java","AcceptService.java","ChipView.java","SampleActivity.java","SummaryReceiver.java","AvoidMapActivity.java" }).FullName
$tests = (Get-ChildItem test -Filter *Check.java).FullName
javac -encoding UTF-8 -Xlint:-options -cp $jar -d $out $src $tests
if ($LASTEXITCODE) { throw "compile failed" }
$failed = 0
foreach ($t in Get-ChildItem test -Filter *Check.java) {
  $cls = "com.edvenswa.autoaccept." + $t.BaseName
  java -ea -cp "$out;$jar" $cls
  if ($LASTEXITCODE) { $failed++; Write-Host "FAILED: $cls" }
}
if ($failed) { Write-Host "$failed check(s) failed"; exit 1 }
Write-Host "all checks passed"
