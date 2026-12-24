<#
全種類のテストを強制的に走らせ、モジュールごとの件数と時間を出す (Windows 用)。
  pwsh scripts/test-all.ps1                             全部
  pwsh scripts/test-all.ps1 :common:desktopTest --rerun --tests '*AreaTable*'   一部だけ
Windows 11 は窓を持たないプロセスを省電力コアへ回すことがあり、テストが 2 倍遅くなる
(DxfExportResponsivenessTest 116 秒 → 57 秒、2026-12-24)。
gradle が起動した java だけ、その対象から外す。PC の設定は変えない。
#>
$ErrorActionPreference = 'Stop'
$repo = Split-Path $PSScriptRoot
$tasks = if ($args.Count) { $args } else {
    ':common:desktopTest', '--rerun', ':app:testDevDebugUnitTest', '--rerun', ':desktop:test', '--rerun',
    ':common:compileKotlinWasmJs', '--continue'
}
Add-Type -Namespace Tl -Name Power -MemberDefinition @'
[StructLayout(LayoutKind.Sequential)] struct State { public uint Version, Control, Flags; }
[DllImport("kernel32")] static extern System.IntPtr OpenProcess(uint access, bool inherit, int id);
[DllImport("kernel32")] static extern bool CloseHandle(System.IntPtr h);
[DllImport("kernel32")] static extern bool SetProcessInformation(System.IntPtr h, int cls, ref State s, int size);
public static bool Full(int id) {
    var h = OpenProcess(0x0200, false, id);
    if (h == System.IntPtr.Zero) return false;
    var s = new State { Version = 1, Control = 1, Flags = 0 };
    try { return SetProcessInformation(h, 4, ref s, 12); } finally { CloseHandle(h); }
}
'@
$start = Get-Date
$log = Join-Path $repo 'build\test-all.log' # 作業フォルダごと (並行して回しても混ざらない)
$null = New-Item -ItemType Directory -Force (Split-Path $log)
$line = '/d /c ".\gradlew.bat ' + (($tasks | ForEach-Object { if ($_ -match '[\s*]') { "`"$_`"" } else { $_ } }) -join ' ') + " > `"$log`" 2>&1`""
$gradle = Start-Process cmd.exe $line -WorkingDirectory $repo -WindowStyle Hidden -PassThru
$null = $gradle.Handle
$done = @{}
while (-not $gradle.HasExited) {
    foreach ($p in Get-Process java -ErrorAction SilentlyContinue) {
        if ($done.ContainsKey($p.Id)) { continue }
        $cmd = (Get-CimInstance Win32_Process -Filter "ProcessId=$($p.Id)").CommandLine
        if ($cmd -match 'org\.gradle|worker\.org\.gradle|kotlin.*daemon') { $null = [Tl.Power]::Full($p.Id) }
        $done[$p.Id] = $true
    }
    Start-Sleep -Milliseconds 300
}
Select-String -Path $log -Pattern '^e: |FAILED|^BUILD|went wrong' | ForEach-Object Line
foreach ($dir in 'common/build/test-results/desktopTest', 'app/build/test-results/testDevDebugUnitTest', 'desktop/build/test-results/test') {
    $files = @(Get-ChildItem (Join-Path $repo $dir) -Filter *.xml -ErrorAction SilentlyContinue | Where-Object LastWriteTime -gt $start)
    if (-not $files) { continue }
    $suites = $files | ForEach-Object { ([xml](Get-Content $_.FullName -Raw -Encoding UTF8)).testsuite }
    $sum = { param($name) ($suites | ForEach-Object { [int]$_.$name } | Measure-Object -Sum).Sum }
    $slow = $suites | Sort-Object { [double]$_.time } -Descending | Select-Object -First 3 | ForEach-Object { "$($_.name.Split('.')[-1]) $([int][double]$_.time)s" }
    '{0}: tests {1} failed {2} skipped {3}  slowest: {4}' -f $dir.Split('/')[0], (& $sum tests), ((& $sum failures) + (& $sum errors)), (& $sum skipped), ($slow -join ', ')
}
"$([int]((Get-Date) - $start).TotalSeconds)s  log: $log"
exit $gradle.ExitCode
