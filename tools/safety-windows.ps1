# Осмотр готового установщика на чистом Windows: антивирус, что меняет в системе, куда ходит по сети, что остаётся после удаления.
param([string]$Exe)
$ErrorActionPreference = 'Continue'; [Console]::OutputEncoding = [Text.Encoding]::UTF8; $script:bad = @()
function Say($s) { Write-Host "## $s" }
function Check($name, $ok, $more = '') { Say ("{0} {1} {2}" -f $(if ($ok) { 'OK   ' } else { 'ПЛОХО' }), $name, $more); if (-not $ok) { $script:bad += $name } }
$Exe = (Resolve-Path $Exe).Path
Say "файл: $((Get-Item $Exe).Length) байт, SHA-256 $((Get-FileHash $Exe).Hash)"; Say "подпись: $((Get-AuthenticodeSignature $Exe).Status)"

# ---------- антивирус: сначала убеждаемся, что он вообще ловит (учебный «вирус» EICAR), потом смотрим файл
$mp = Get-ChildItem 'C:\ProgramData\Microsoft\Windows Defender\Platform\*\MpCmdRun.exe' -ErrorAction SilentlyContinue | Sort-Object FullName | Select-Object -Last 1 -ExpandProperty FullName
if (-not $mp) { $mp = 'C:\Program Files\Windows Defender\MpCmdRun.exe' }
& $mp -SignatureUpdate | Out-Null; $st = Get-MpComputerStatus -ErrorAction SilentlyContinue; Say "Defender: базы $($st.AntivirusSignatureVersion) от $($st.AntivirusSignatureLastUpdated)"
function Scan($p) { $o = & $mp -Scan -ScanType 3 -File $p -DisableRemediation 2>&1 | Out-String; return @($LASTEXITCODE, $o) }
$t = "$env:RUNNER_TEMP\probe"; New-Item -ItemType Directory -Force $t | Out-Null
[IO.File]::WriteAllText("$t\eicar.com", 'X5O!P%@AP[4\PZX54(P^)7CC)7}$' + 'EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*')
$r = Scan "$t\eicar.com"; $works = ($r[0] -eq 2 -or $r[1] -match 'EICAR'); Check 'антивирус работает (ловит учебный образец)' $works "код $($r[0])"; Remove-Item "$t\eicar.com" -Force -ErrorAction SilentlyContinue
$r = Scan $Exe; Check 'антивирус: установщик чист' ($r[0] -eq 0) "код $($r[0]) $(($r[1] -split "`n" | Select-String 'found|Threat') -join ' ')"

# ---------- снимок системы до и после
function Snap {
  $s = @{}
  $s['автозапуск'] = foreach ($k in 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run','HKCU:\Software\Microsoft\Windows\CurrentVersion\RunOnce','HKLM:\Software\Microsoft\Windows\CurrentVersion\Run','HKLM:\Software\Microsoft\Windows\CurrentVersion\RunOnce') { if (Test-Path $k) { (Get-Item $k).Property | ForEach-Object { "$k $_" } } }
  $s['папка автозапуска'] = Get-ChildItem "$env:APPDATA\Microsoft\Windows\Start Menu\Programs\Startup","$env:ProgramData\Microsoft\Windows\Start Menu\Programs\Startup" -ErrorAction SilentlyContinue | ForEach-Object FullName
  $s['службы'] = Get-CimInstance Win32_Service | ForEach-Object { $_.Name -replace '_[0-9a-f]{4,}$','' } | Sort-Object -Unique
  $s['драйверы'] = Get-CimInstance Win32_SystemDriver | ForEach-Object Name
  $s['задания по расписанию'] = Get-ScheduledTask | ForEach-Object { $_.TaskPath + $_.TaskName }
  $s['правила брандмауэра'] = Get-NetFirewallRule | ForEach-Object DisplayName | Sort-Object -Unique
  $s['корневые сертификаты'] = Get-ChildItem Cert:\LocalMachine\Root,Cert:\CurrentUser\Root | ForEach-Object Thumbprint | Sort-Object -Unique
  $s['файл hosts'] = (Get-FileHash C:\Windows\System32\drivers\etc\hosts).Hash
  $s['исключения антивируса'] = (Get-MpPreference).ExclusionPath
  $s['пользователи'] = Get-LocalUser | ForEach-Object Name
  $s['программы на весь компьютер'] = Get-ChildItem 'HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall','HKLM:\Software\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall' | ForEach-Object PSChildName
  return $s
}
function Compare-Snap($a, $b, $when) { foreach ($k in $a.Keys) { $new = @($b[$k] | Where-Object { $_ -and $_ -notin $a[$k] }); $mine = @($new | Where-Object { $_ -match 'pomog|помог|java|jna' })
  Check "$when — ${k}: ничего от Помогайки" ($mine.Count -eq 0 -and ($k -notin @('файл hosts','корневые сертификаты','исключения антивируса','пользователи') -or $new.Count -eq 0)) $(if ($new.Count) { "(новое в системе: $(($new | Select-Object -First 5) -join '; '))" }) } }
$before = Snap

# ---------- установка и жизнь под наблюдением
$i = Start-Process $Exe -ArgumentList '/quiet','/norestart' -PassThru; $i.WaitForExit(120000) | Out-Null; Start-Sleep 4
$app = "$env:LOCALAPPDATA\Pomogayka\Pomogayka.exe"; Check 'ставится в папку пользователя' (Test-Path $app) $app
$r = Scan "$env:LOCALAPPDATA\Pomogayka"; Check 'антивирус: установленная программа чиста' ($r[0] -eq 0) "код $($r[0])"
Compare-Snap $before (Snap) 'после установки'
$all = Get-ChildItem "$env:LOCALAPPDATA\Pomogayka" -Recurse -Include *.exe,*.dll; $un = @($all | Where-Object { (Get-AuthenticodeSignature $_.FullName).Status -ne 'Valid' }); Say "программных файлов: $($all.Count), без подписи: $($un.Count) ($(($un | Select-Object -First 8 -ExpandProperty Name) -join ', '))"
$pm = "$t\Procmon64.exe"; try { Invoke-WebRequest https://live.sysinternals.com/Procmon64.exe -OutFile $pm -UseBasicParsing; $sig = Get-AuthenticodeSignature $pm; if ($sig.Status -ne 'Valid' -or $sig.SignerCertificate.Subject -notmatch 'Microsoft') { throw 'подпись' } } catch { $pm = $null; Say "Process Monitor не скачался: $_" }
if ($pm) { Start-Process $pm -ArgumentList '/AcceptEula','/Quiet','/Minimized','/BackingFile',"$t\log.pml"; & $pm /WaitForIdle | Out-Null }
# след от версии 1.0.14, где запуск вместе с Windows ещё был: программа должна его убрать
Set-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run' -Name Pomogayka -Value "`"$app`"" -Force
Start-Process $app; $net = @{}; $kids = @{}; $mem = @(); $wins = Get-Date
while (((Get-Date) - $wins).TotalSeconds -lt 60) {
  $p = @(Get-CimInstance Win32_Process | Where-Object { $_.ExecutablePath -like "$env:LOCALAPPDATA\Pomogayka\*" }); $ids = $p.ProcessId
  Get-CimInstance Win32_Process | Where-Object { $_.ParentProcessId -in $ids -and $_.ProcessId -notin $ids } | ForEach-Object { $kids[$_.Name] = $_.CommandLine }
  Get-NetTCPConnection -ErrorAction SilentlyContinue | Where-Object { $_.OwningProcess -in $ids } | ForEach-Object { $net["TCP $($_.LocalAddress):$($_.LocalPort) -> $($_.RemoteAddress):$($_.RemotePort) $($_.State)"] = $_ }
  Get-NetUDPEndpoint -ErrorAction SilentlyContinue | Where-Object { $_.OwningProcess -in $ids } | ForEach-Object { $net["UDP $($_.LocalAddress):$($_.LocalPort)"] = $_ }
  $q = Get-Process -Id $ids -ErrorAction SilentlyContinue; $mem += [pscustomobject]@{ mb = [int](($q | Measure-Object PrivateMemorySize64 -Sum).Sum / 1MB); h = ($q | Measure-Object HandleCount -Sum).Sum; th = ($q | ForEach-Object { $_.Threads.Count } | Measure-Object -Sum).Sum }
  Start-Sleep 2 }
Check 'программа работает' ($ids.Count -gt 0) "процессов $($ids.Count)"
$out = @($net.Keys | Where-Object { $_ -notmatch '^TCP (127\.0\.0\.1|::1|::ffff:127)' }); Check 'сеть: наружу не ходит и снаружи не слушает' ($out.Count -eq 0) ($net.Keys -join '; ')
Check 'других программ не запускает' (@($kids.Keys | Where-Object { $_ -ne 'conhost.exe' }).Count -eq 0) ($kids.Keys -join '; ')
Say "память, МБ: в начале $($mem[4].mb), в конце $($mem[-1].mb); дескрипторов $($mem[4].h) → $($mem[-1].h); потоков $($mem[4].th) → $($mem[-1].th)"
if ($pm) {
  & $pm /Terminate | Out-Null; Start-Sleep 4; Start-Process $pm -ArgumentList '/AcceptEula','/Quiet','/OpenLog',"$t\log.pml",'/SaveAs',"$t\log.csv" -Wait
  if (Test-Path "$t\log.csv") {
    $w = @{}; $n = 0; $k = 0; $rd = [IO.StreamReader]::new("$t\log.csv"); $null = $rd.ReadLine()
    while ($null -ne ($l = $rd.ReadLine())) { if (-not $l.Contains('"Pomogayka.exe"')) { continue }; $n++; $c = $l.Trim('"') -split '","'; $op = $c[3]; $path = $c[4]
      if ($op -match '^(TCP|UDP)') { $w["сеть: $op $path"]++ ; continue }
      if ($c[5] -ne 'SUCCESS') { continue }
      if ($op -in 'WriteFile','RegSetValue','RegCreateKey','RegDeleteKey','RegDeleteValue','SetRenameInformationFile','SetDispositionInformationFile','SetDispositionInformationEx' -or $op -eq 'Process Create') { $w["$op $path"]++ } }
    $rd.Close(); Say "Process Monitor: событий программы $n; изменений — разных мест $($w.Count):"; Check 'Process Monitor увидел программу' ($n -gt 100)
    $w.Keys | Sort-Object | Select-Object -First 90 | ForEach-Object { Say "   $_  x$($w[$_])" }
  } else { Say 'журнал Process Monitor не сохранился' } }
Compare-Snap $before (Snap) 'после работы'
Check 'не запускается вместе с Windows' ($null -eq (Get-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run').Pomogayka)

# ---------- легко ли выключить, даже если завис
Add-Type @'
using System; using System.Runtime.InteropServices;
public static class Keys { [DllImport("user32.dll")] public static extern void keybd_event(byte k, byte s, uint f, UIntPtr e); [DllImport("ntdll.dll")] public static extern int NtSuspendProcess(IntPtr h); }
'@
function Pets { @(Get-Process Pomogayka -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $app }) }
function Gone($sec) { $t0 = Get-Date; while (((Get-Date) - $t0).TotalSeconds -lt $sec) { if ((Pets).Count -eq 0) { return [math]::Round(((Get-Date) - $t0).TotalSeconds, 1) }; Start-Sleep -Milliseconds 200 }; return -1 }
function Open-Pet($a) { if ($a) { Start-Process $app -ArgumentList $a } else { Start-Process $app }; Start-Sleep 9 }
$stop = "$env:LOCALAPPDATA\Pomogayka\Pomogayka STOP.exe"
$lnk = @(Get-ChildItem "$env:USERPROFILE\Desktop","$env:PUBLIC\Desktop","$env:APPDATA\Microsoft\Windows\Start Menu" -Recurse -Filter '*STOP*.lnk' -ErrorAction SilentlyContinue | ForEach-Object FullName)
Check 'ярлык STOP на рабочем столе и в меню «Пуск»' ((Test-Path $stop) -and $lnk.Count -ge 2) ($lnk -join '; ')
Check 'приоритет ниже остальных программ' (@(Pets | Where-Object PriorityClass -eq 'BelowNormal').Count -ge 1) ((Pets | ForEach-Object PriorityClass) -join ', ')
Start-Process $stop; $s = Gone 15; Check 'ярлык STOP закрывает' ($s -ge 0) "через $s с"
Open-Pet; Check 'снова открывается' ((Pets).Count -gt 0)
foreach ($k in 0x11,0x12,0x50) { [Keys]::keybd_event($k, 0, 0, [UIntPtr]::Zero) }; foreach ($k in 0x50,0x12,0x11) { [Keys]::keybd_event($k, 0, 2, [UIntPtr]::Zero) }
$s = Gone 10; Check 'Ctrl+Alt+P закрывает' ($s -ge 0) "через $s с"; Pets | Stop-Process -Force -ErrorAction SilentlyContinue; Start-Sleep 1
Open-Pet; Pets | ForEach-Object { [Keys]::NtSuspendProcess($_.Handle) | Out-Null }; Start-Process $stop; $s = Gone 20; Check 'ярлык STOP закрывает намертво зависшего' ($s -ge 0) "через $s с"; Pets | Stop-Process -Force -ErrorAction SilentlyContinue; Start-Sleep 1
Start-Process $app -ArgumentList '--hang'; Start-Sleep 5; Check 'зависнет — ещё работает' ((Pets).Count -gt 0); $s = Gone 45; Check 'завис — закрылся сам' ($s -ge 0) "через $s с"
Open-Pet

# ---------- удаление
Get-CimInstance Win32_Process | Where-Object { $_.ExecutablePath -like "$env:LOCALAPPDATA\Pomogayka\*" } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }; Start-Sleep 3
$u = Get-ChildItem 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall','HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall','HKLM:\Software\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall' -ErrorAction SilentlyContinue | Where-Object { $_.GetValue('DisplayName') -like 'Pomogayka*' } | Select-Object -First 1
Check 'видна в списке «Приложения», чтобы удалить' ($null -ne $u -and $u.GetValue('SystemComponent') -ne 1) $(if ($u) { "$($u.Name) | $($u.GetValue('DisplayName')) $($u.GetValue('DisplayVersion')) | $($u.GetValue('UninstallString'))" })
if (-not $u) { Say "установщик Windows знает: $((Get-CimInstance Win32_Product | Where-Object Name -match 'pomog' | ForEach-Object { "$($_.Name) $($_.IdentifyingNumber) $($_.AssignmentType)" }) -join '; ')"; Say "нет в реестре; похожее: $((Get-ChildItem 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall' -ErrorAction SilentlyContinue | ForEach-Object PSChildName) -join '; ')" }
if ($u) { $x = Start-Process msiexec -ArgumentList '/x',$u.PSChildName,'/quiet','/norestart' -PassThru -Wait; Start-Sleep 3; Check 'удаляется' ($x.ExitCode -eq 0) "код $($x.ExitCode)" }
$left = @(Get-ChildItem "$env:LOCALAPPDATA\Pomogayka","$env:APPDATA\Pomogayka" -Recurse -ErrorAction SilentlyContinue | ForEach-Object FullName) + @(Get-ChildItem "$env:USERPROFILE\Desktop","$env:PUBLIC\Desktop","$env:APPDATA\Microsoft\Windows\Start Menu" -Recurse -ErrorAction SilentlyContinue | Where-Object Name -match 'pomog' | ForEach-Object FullName)
Check 'после удаления файлов не осталось' ($left.Count -eq 0) ($left -join '; ')
Say "настройки питомца в реестре остались: $(Test-Path 'HKCU:\Software\JavaSoft\Prefs\pomogayka')"
Say $(if ($script:bad) { "ИТОГ: $($script:bad -join ', ')" } else { 'ИТОГ: всё хорошо' }); exit $script:bad.Count
