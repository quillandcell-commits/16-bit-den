# 16-Bit Den screenshot runner (adapted from Cartridge Den's).
# Double-click run.bat once: it runs steps.txt, and if steps.txt says "serve" it then keeps
# watching store-assets\shoot\queue\ for new step files (*.txt), runs each one and moves it to
# queue\done\. A step file with the line "quit" stops it. Everything is logged to
# store-assets\screenshots\raw\log.txt (and per batch to raw\<batch>.log).
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$proj = (Resolve-Path (Join-Path $here '..\..')).Path
$raw = Join-Path $proj 'store-assets\screenshots\raw'
$queue = Join-Path $here 'queue'
New-Item -ItemType Directory -Force $raw, $queue, (Join-Path $queue 'done') | Out-Null
$log = Join-Path $raw 'log2.txt'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$script:batchLog = $null
"=== run $(Get-Date) ===" | Out-File $log -Encoding utf8
function L($s) { "$s" | Out-File $log -Append -Encoding utf8; if ($script:batchLog) { "$s" | Out-File $script:batchLog -Append -Encoding utf8 } }
function A { & $adb @args 2>&1 | ForEach-Object { L $_ } }
function FindNode($attr, $want) {
  A shell uiautomator dump /sdcard/bdshoot/_t.xml
  $tx = Join-Path $raw '_t.xml'
  A pull /sdcard/bdshoot/_t.xml $tx
  [xml]$doc = Get-Content $tx -Encoding UTF8
  $nodes = $doc.SelectNodes('//node')
  $n = $nodes | Where-Object { $_.GetAttribute($attr) -eq $want } | Select-Object -First 1
  if ($n -eq $null) { $n = $nodes | Where-Object { $_.GetAttribute($attr) -like "*$want*" } | Select-Object -First 1 }
  return $n
}
function Center($n) {
  $m = [regex]::Match($n.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
  return @([int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2), [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2))
}
function RunLine($t) {
  $t = $t.Trim()
  if ($t -eq '' -or $t.StartsWith('#')) { return $true }
  $sp = $t.IndexOf(' ')
  if ($sp -lt 0) { $cmd = $t; $rest = '' } else { $cmd = $t.Substring(0, $sp); $rest = $t.Substring($sp + 1) }
  L "> $t"
  switch ($cmd) {
    'sh'   { A shell $rest }
    'wait' { Start-Sleep -Milliseconds ([int]([double]$rest * 1000)) }
    'shot' { A shell screencap -p "/sdcard/bdshoot/$rest.png"; A pull "/sdcard/bdshoot/$rest.png" (Join-Path $raw "$rest.png") }
    'dump' { A shell uiautomator dump "/sdcard/bdshoot/$rest.xml"; A pull "/sdcard/bdshoot/$rest.xml" (Join-Path $raw "$rest.xml") }
    'pull' { $p = $rest.Split('|'); A pull $p[0].Trim() (Join-Path $proj $p[1].Trim()) }
    'push' { $p = $rest.Split('|'); A push (Join-Path $proj $p[0].Trim()) $p[1].Trim() }
    'tapt' { $n = FindNode 'text' $rest
             if ($n -eq $null) { L "ABORT: text not found: $rest"; return $false }
             $c = Center $n; L "tap '$rest' at $($c[0]) $($c[1])"; A shell input tap $c[0] $c[1] }
    'tapd' { $n = FindNode 'content-desc' $rest
             if ($n -eq $null) { L "ABORT: description not found: $rest"; return $false }
             $c = Center $n; L "tap desc '$rest' at $($c[0]) $($c[1])"; A shell input tap $c[0] $c[1] }
    'win'    { cmd /c $rest 2>&1 | ForEach-Object { L $_ } }
    'start'  { Start-Process -FilePath 'cmd.exe' -ArgumentList "/c $rest" -WindowStyle Minimized; L 'started' }
    'serial' { $env:ANDROID_SERIAL = $rest; L "serial = $rest" }
    'need' {
      $p = $rest.Split('|'); $f = Join-Path $proj $p[0].Trim(); $min = [long]$p[1]
      if ((Test-Path $f) -and ((Get-Item $f).Length -ge $min)) { L "ok: $((Get-Item $f).Length) bytes" }
      else { L "ABORT: $f missing or smaller than $min bytes"; return $false }
    }
    'boot' {  # wait for the emulator to finish booting (up to N seconds)
      $deadline = (Get-Date).AddSeconds([int]$rest)
      do { Start-Sleep 3; $b = (& $adb shell getprop sys.boot_completed 2>$null) } while ("$b".Trim() -ne '1' -and (Get-Date) -lt $deadline)
      L "boot_completed = $b"
    }
    'serve' { $script:serve = $true }
    'quit'  { $script:quit = $true }
    default { L "unknown command: $cmd" }
  }
  return $true
}
$script:serve = $false; $script:quit = $false
foreach ($line in Get-Content (Join-Path $here 'steps.txt')) { if (-not (RunLine $line)) { break } }
A shell mkdir -p /sdcard/bdshoot
while ($script:serve -and -not $script:quit) {
  $f = Get-ChildItem $queue -Filter '*.txt' | Sort-Object Name | Select-Object -First 1
  if ($f -eq $null) { Start-Sleep -Milliseconds 700; continue }
  Start-Sleep -Milliseconds 300
  $script:batchLog = Join-Path $raw ($f.BaseName + '.log')
  "=== batch $($f.Name) $(Get-Date) ===" | Out-File $script:batchLog -Encoding utf8
  foreach ($line in Get-Content $f.FullName) { if (-not (RunLine $line)) { break }; if ($script:quit) { break } }
  L "=== end $($f.Name) $(Get-Date) ==="
  Move-Item -Force $f.FullName (Join-Path $queue "done\$($f.Name)")
  $script:batchLog = $null
}
L "=== done $(Get-Date) ==="
