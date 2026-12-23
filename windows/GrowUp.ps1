<#
  Grow Up for Windows: a hard Reddit block (plus an optional adult-site filter).

  How it blocks:
    1. Windows hosts file: Reddit's addresses go nowhere, in every app.
    2. Browser policies (Edge, Chrome, Brave, Firefox): Reddit is on the browser's
       "blocked by your organization" list, and the browser's own private DNS is
       switched off so it can't skip the hosts file or the filter.
    3. Optional: the PC's DNS is set to Cloudflare for Families (blocks adult sites
       and malware) and SafeSearch is forced on, so it works on any Wi-Fi.

  How it stays on:
    A Windows scheduled task runs this script as SYSTEM at startup and every 5 minutes
    and puts back anything that was removed.

  How to turn it off (on purpose, slowly):
    Run "Request unlock". 24 hours later the task removes every block and itself.
    "Cancel unlock" stops a pending request.

  Run with one of: -Install, -Enforce, -Status, -RequestUnlock, -CancelUnlock
  (use the .cmd files next to this script; they ask for admin rights for you).
#>
[CmdletBinding()]
param(
    [switch]$Install,
    [switch]$Enforce,
    [switch]$Status,
    [switch]$RequestUnlock,
    [switch]$CancelUnlock
)

# ======================= SETTINGS =======================
# Sites to block. Subdomains are covered by the browser policies; the hosts file
# needs every name spelled out, so the common Reddit ones are listed below too.
$BlockedSites = @('reddit.com', 'redd.it', 'redditmedia.com', 'redditstatic.com', 'reddit.app.link')

$HostsNames = @(
    'reddit.com', 'www.reddit.com', 'old.reddit.com', 'new.reddit.com', 'np.reddit.com',
    'm.reddit.com', 'i.reddit.com', 'sh.reddit.com', 'oauth.reddit.com', 'gateway.reddit.com',
    'gql.reddit.com', 'gql-fed.reddit.com', 'out.reddit.com', 'chat.reddit.com', 'amp.reddit.com',
    'redd.it', 'i.redd.it', 'v.redd.it', 'preview.redd.it', 'external-preview.redd.it',
    'redditmedia.com', 'www.redditmedia.com', 'styles.redditmedia.com', 'emoji.redditmedia.com',
    'thumbs.redditmedia.com', 'a.thumbs.redditmedia.com', 'b.thumbs.redditmedia.com',
    'redditstatic.com', 'www.redditstatic.com', 'reddit.app.link'
)

# $true = also block adult sites on this PC (Cloudflare for Families DNS + SafeSearch).
$BlockAdult = $true

# How long an unlock request takes to go through.
$UnlockDelayHours = 24
# ========================================================

$ErrorActionPreference = 'Stop'
$Home_   = Join-Path $env:ProgramData 'GrowUp'
$Script_ = Join-Path $Home_ 'GrowUp.ps1'
$ReqDir  = Join-Path $Home_ 'requests'
$Unlock  = Join-Path $ReqDir 'unlock-requested.txt'   # admins can create/delete this (it's only a flag)
$Seen    = Join-Path $Home_ 'unlock-clock.txt'          # only SYSTEM can write this: the real timer
$LogFile = Join-Path $Home_ 'growup.log'               # SYSTEM writes it; admins can only read it
$Ticks   = Join-Path $Home_ 'unlock-ticks.txt'         # runs counted since the unlock request: a clock that can't be wound forward
$Task    = 'GrowUp Enforcer'
$Hosts   = Join-Path $env:SystemRoot 'System32\drivers\etc\hosts'
$Begin   = '# >>> GrowUp block (managed automatically; removing it does nothing) >>>'
$End     = '# <<< GrowUp block <<<'

$FamilyDnsV4 = @('1.1.1.3', '1.0.0.3')
$FamilyDnsV6 = @('2606:4700:4700::1113', '2606:4700:4700::1003')

function Write-Log([string]$msg) {
    $line = '{0}  {1}' -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $msg
    try {
        if (Test-Path $Home_) {
            Add-Content -Path $LogFile -Value $line -Encoding UTF8
            # keep the log small
            $all = Get-Content $LogFile
            if ($all.Count -gt 400) { $all | Select-Object -Last 300 | Set-Content $LogFile -Encoding UTF8 }
        }
    } catch { }
    Write-Host $msg
}

function Assert-Admin {
    $id = [Security.Principal.WindowsIdentity]::GetCurrent()
    $p = New-Object Security.Principal.WindowsPrincipal($id)
    if (-not $p.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        throw 'This needs to run as administrator. Use the .cmd files, which ask for it.'
    }
}

# ---------------- hosts file ----------------
function Get-HostsWithoutBlock {
    $lines = @()
    if (Test-Path $Hosts) { $lines = @(Get-Content $Hosts -Encoding Default) }
    $out = New-Object System.Collections.Generic.List[string]
    $inside = $false
    foreach ($l in $lines) {
        if ($l -eq $Begin) { $inside = $true; continue }
        if ($l -eq $End) { $inside = $false; continue }
        if (-not $inside) { $out.Add($l) }
    }
    # drop trailing blank lines
    while ($out.Count -gt 0 -and $out[$out.Count - 1].Trim() -eq '') { $out.RemoveAt($out.Count - 1) }
    return ,$out
}

function Set-HostsBlock([bool]$on) {
    $base = Get-HostsWithoutBlock
    $new = New-Object System.Collections.Generic.List[string]
    $new.AddRange([string[]]$base)
    if ($on) {
        $new.Add('')
        $new.Add($Begin)
        foreach ($h in $HostsNames) {
            $new.Add("0.0.0.0 $h")
            $new.Add(":: $h")
        }
        $new.Add($End)
    }
    $current = ''
    if (Test-Path $Hosts) { $current = (Get-Content $Hosts -Raw -Encoding Default) }
    if ($null -eq $current) { $current = '' }
    $wanted = ($new -join "`r`n") + "`r`n"
    if ($current -ne $wanted) {
        # a read-only hosts file would otherwise quietly keep the block off
        try { if (Test-Path $Hosts) { (Get-Item $Hosts -Force).IsReadOnly = $false } } catch { }
        # hosts can be briefly locked by the DNS service; retry a few times
        $done = $false
        for ($i = 0; $i -lt 5; $i++) {
            try {
                [IO.File]::WriteAllText($Hosts, $wanted, [Text.Encoding]::ASCII)
                $done = $true
                break
            } catch { Start-Sleep -Milliseconds 400 }
        }
        try { Clear-DnsClientCache } catch { }
        if (-not $done) { Write-Log 'Could not write the hosts file (will try again in 5 minutes)' }
        elseif ($on) { Write-Log 'Hosts file block put back' } else { Write-Log 'Hosts file block removed' }
    }
}

# ---------------- browser policies ----------------
# Chromium-family browsers share the same policy names.
$ChromiumKeys = @(
    'HKLM:\SOFTWARE\Policies\Microsoft\Edge',
    'HKLM:\SOFTWARE\Policies\Google\Chrome',
    'HKLM:\SOFTWARE\Policies\BraveSoftware\Brave'
)
$FirefoxKey = 'HKLM:\SOFTWARE\Policies\Mozilla\Firefox'

# Every value this script owns, so it can remove exactly those and nothing else.
function Set-Value($key, $name, $value, $type) {
    if (-not (Test-Path $key)) { New-Item -Path $key -Force | Out-Null }
    $cur = $null
    try { $cur = (Get-ItemProperty -Path $key -Name $name -ErrorAction Stop).$name } catch { }
    if ($cur -ne $value) {
        New-ItemProperty -Path $key -Name $name -Value $value -PropertyType $type -Force | Out-Null
        return $true
    }
    return $false
}

function Remove-Value($key, $name) {
    if (Test-Path $key) { Remove-ItemProperty -Path $key -Name $name -ErrorAction SilentlyContinue }
}

# Our block-list entries are stored under high numbers (900+) so they don't collide
# with any list a workplace or another tool may have set.
$ListStart = 900

function Set-BrowserPolicies([bool]$on) {
    $changed = $false
    foreach ($k in $ChromiumKeys) {
        $list = "$k\URLBlocklist"
        for ($i = 0; $i -lt 50; $i++) { if (-not $on -or $i -ge $BlockedSites.Count) { Remove-Value $list ([string]($ListStart + $i)) } }
        if ($on) {
            for ($i = 0; $i -lt $BlockedSites.Count; $i++) {
                if (Set-Value $list ([string]($ListStart + $i)) $BlockedSites[$i] 'String') { $changed = $true }
            }
            # Browser's own encrypted DNS would skip the hosts file and the family filter.
            if (Set-Value $k 'DnsOverHttpsMode' 'off' 'String') { $changed = $true }
            # No guest windows and no new browser profiles: nowhere unmanaged to hide.
            # (They'd be blocked anyway; this just removes the temptation to try.)
            if (Set-Value $k 'BrowserGuestModeEnabled' 0 'DWord') { $changed = $true }
            if (Set-Value $k 'BrowserAddPersonEnabled' 0 'DWord') { $changed = $true }
            if ($BlockAdult) {
                if (Set-Value $k 'ForceGoogleSafeSearch' 1 'DWord') { $changed = $true }
                if ($k -like '*Edge') { if (Set-Value $k 'ForceBingSafeSearch' 2 'DWord') { $changed = $true } }
            } else {
                Remove-Value $k 'ForceGoogleSafeSearch'; Remove-Value $k 'ForceBingSafeSearch'
            }
        } else {
            foreach ($n in 'DnsOverHttpsMode', 'ForceGoogleSafeSearch', 'ForceBingSafeSearch',
                           'BrowserGuestModeEnabled', 'BrowserAddPersonEnabled') { Remove-Value $k $n }
        }
    }

    # Firefox
    $ffBlock = "$FirefoxKey\WebsiteFilter\Block"
    $ffDoh = "$FirefoxKey\DNSOverHTTPS"
    for ($i = 0; $i -lt 100; $i++) { if (-not $on -or $i -ge ($BlockedSites.Count * 2)) { Remove-Value $ffBlock ([string]($ListStart + $i)) } }
    if ($on) {
        $n = 0
        foreach ($s in $BlockedSites) {
            if (Set-Value $ffBlock ([string]($ListStart + $n)) "*://$s/*" 'String') { $changed = $true }; $n++
            if (Set-Value $ffBlock ([string]($ListStart + $n)) "*://*.$s/*" 'String') { $changed = $true }; $n++
        }
        if (Set-Value $ffDoh 'Enabled' 0 'DWord') { $changed = $true }
        if (Set-Value $ffDoh 'Locked' 1 'DWord') { $changed = $true }
    } else {
        Remove-Value $ffDoh 'Enabled'; Remove-Value $ffDoh 'Locked'
    }

    if ($changed) { Write-Log 'Browser block put back' }
}

# ---------------- family DNS on the PC ----------------
function Get-Adapters([switch]$All) {
    if ($All) { Get-NetAdapter -Physical -ErrorAction SilentlyContinue }
    else { Get-NetAdapter -Physical -ErrorAction SilentlyContinue | Where-Object { $_.Status -eq 'Up' } }
}

function Set-FamilyDns([bool]$on) {
    foreach ($a in (Get-Adapters -All:(-not $on))) {         # turning off: unplugged adapters too
        if ($on) {
            $v4 = (Get-DnsClientServerAddress -InterfaceIndex $a.ifIndex -AddressFamily IPv4).ServerAddresses
            $v6 = (Get-DnsClientServerAddress -InterfaceIndex $a.ifIndex -AddressFamily IPv6).ServerAddresses
            if ((($v4 -join ',') -ne ($FamilyDnsV4 -join ',')) -or (($v6 -join ',') -ne ($FamilyDnsV6 -join ','))) {
                Set-DnsClientServerAddress -InterfaceIndex $a.ifIndex -ServerAddresses ($FamilyDnsV4 + $FamilyDnsV6)
                Write-Log "Adult filter DNS put back on $($a.Name)"
            }
        } else {
            # only undo our own DNS: leave any you set yourself alone
            $v4 = (Get-DnsClientServerAddress -InterfaceIndex $a.ifIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue).ServerAddresses
            if (($v4 -join ',') -eq ($FamilyDnsV4 -join ',')) {
                Set-DnsClientServerAddress -InterfaceIndex $a.ifIndex -ResetServerAddresses
            }
        }
    }
    if (-not $on) { Write-Log 'PC DNS set back to automatic' }
    try { Clear-DnsClientCache } catch { }
}

# ---------------- install / task / unlock ----------------
function Lock-Folder {
    # SYSTEM can change the files; administrators can only read and run them, so the
    # script can't be quietly edited to do nothing. (An admin can still take ownership:
    # this is about friction, not a fortress.)
    & icacls $Home_ /inheritance:r /grant:r '*S-1-5-18:(OI)(CI)F' '*S-1-5-32-544:(OI)(CI)RX' '*S-1-5-32-545:(OI)(CI)RX' | Out-Null
    # Unlock requests have to be writable by admins.
    & icacls $ReqDir /grant:r '*S-1-5-32-544:(OI)(CI)M' | Out-Null
}

function Register-Enforcer {
    $action = New-ScheduledTaskAction -Execute 'powershell.exe' `
        -Argument "-NoProfile -NonInteractive -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$Script_`" -Enforce"
    $t1 = New-ScheduledTaskTrigger -AtStartup
    $t2 = New-ScheduledTaskTrigger -AtLogOn
    $t3 = New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(1) -RepetitionInterval (New-TimeSpan -Minutes 5)
    $principal = New-ScheduledTaskPrincipal -UserId 'SYSTEM' -LogonType ServiceAccount -RunLevel Highest
    $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries `
        -StartWhenAvailable -ExecutionTimeLimit (New-TimeSpan -Minutes 5) -MultipleInstances IgnoreNew
    Register-ScheduledTask -TaskName $Task -Action $action -Trigger @($t1, $t2, $t3) `
        -Principal $principal -Settings $settings -Description 'Keeps the Grow Up Reddit block on. Turn off with "Request unlock".' -Force | Out-Null
}

# The clock only starts when the background task (running as SYSTEM) first sees the
# request, and it writes the start time where admins can't edit it. So the 24 hours
# can't be skipped by backdating a file.
function Update-UnlockClock {
    if (Test-Path $Unlock) {
        if (-not (Test-Path $Seen)) {
            [DateTime]::UtcNow.ToString('o') | Set-Content -Path $Seen -Encoding ASCII
            '0' | Set-Content -Path $Ticks -Encoding ASCII
            Write-Log "Unlock request seen. Blocks come off in $UnlockDelayHours hours unless cancelled."
        }
        else {
            # one more 5-minute run has gone by: count it
            $n = 0
            try { $n = [int](Get-Content $Ticks -Raw).Trim() } catch { }
            ($n + 1).ToString() | Set-Content -Path $Ticks -Encoding ASCII
        }
    } elseif (Test-Path $Seen) {
        Remove-Item $Seen, $Ticks -Force -ErrorAction SilentlyContinue
        Write-Log 'Unlock request cancelled.'
    }
}

function Get-UnlockTime {
    if (-not (Test-Path $Unlock) -or -not (Test-Path $Seen)) { return $null }
    try {
        $t = [DateTime]::Parse((Get-Content $Seen -Raw).Trim(), [Globalization.CultureInfo]::InvariantCulture,
                                [Globalization.DateTimeStyles]::RoundtripKind)
        return $t.ToUniversalTime().AddHours($UnlockDelayHours)
    } catch { return $null }
}

function Invoke-Enforce {
    Update-UnlockClock
    $when = Get-UnlockTime
    $ran = 0
    try { $ran = [int](Get-Content $Ticks -Raw).Trim() } catch { }
    # Both have to agree: the date (which can be changed) and the runs counted (which can't be hurried).
    if ($null -ne $when -and [DateTime]::UtcNow -ge $when -and $ran -ge ($UnlockDelayHours * 12)) {
        Write-Log 'Unlock delay is over: removing all blocks.'
        Set-HostsBlock $false
        Set-BrowserPolicies $false
        if ($BlockAdult) { Set-FamilyDns $false }
        Unregister-ScheduledTask -TaskName $Task -Confirm:$false -ErrorAction SilentlyContinue
        Remove-Item $Unlock, $Seen, $Ticks -Force -ErrorAction SilentlyContinue
        Write-Log 'Grow Up is now off. Run Install again to turn it back on.'
        return
    }
    Set-HostsBlock $true
    Set-BrowserPolicies $true
    if ($BlockAdult) { Set-FamilyDns $true }
}

function Show-Status {
    $task = Get-ScheduledTask -TaskName $Task -ErrorAction SilentlyContinue
    if ($null -eq $task) {
        Write-Host 'Grow Up is NOT installed (or has been unlocked).'
        return
    }
    Write-Host 'Grow Up is ON: Reddit is blocked.'
    if ($BlockAdult) { Write-Host 'Adult-site filter is ON for this PC.' }
    $when = Get-UnlockTime
    if ($null -ne $when) {
        $left = $when - [DateTime]::UtcNow
        if ($left.TotalSeconds -lt 0) { $left = New-TimeSpan }
        Write-Host ('Unlock requested: blocks come off in {0}h {1}m (at {2}).' -f `
            [int][Math]::Floor($left.TotalHours), $left.Minutes, $when.ToLocalTime().ToString('ddd HH:mm'))
    } elseif (Test-Path $Unlock) {
        Write-Host "Unlock requested: the $UnlockDelayHours-hour timer starts within 5 minutes."
    } else {
        Write-Host 'No unlock requested.'
    }
    if (Test-Path $LogFile) {
        Write-Host ''
        Write-Host 'Recent activity:'
        Get-Content $LogFile | Select-Object -Last 8 | ForEach-Object { Write-Host "  $_" }
    }
}

# ---------------- main ----------------
if ($Install) {
    Assert-Admin
    if (Test-Path $Home_) { & icacls $Home_ /reset /T /Q | Out-Null }
    New-Item -ItemType Directory -Path $Home_ -Force | Out-Null
    New-Item -ItemType Directory -Path $ReqDir -Force | Out-Null
    if ($PSCommandPath -ne $Script_) { Copy-Item -Path $PSCommandPath -Destination $Script_ -Force }
    Remove-Item $Unlock, $Seen -Force -ErrorAction SilentlyContinue
    Lock-Folder
    Register-Enforcer
    Invoke-Enforce
    Write-Log 'Installed.'
    Write-Host ''
    Write-Host 'Done. Restart any open browsers. Reddit is now blocked.'
    Write-Host "To turn it off later: run 'Request unlock', then wait $UnlockDelayHours hours."
}
elseif ($Enforce) {
    Invoke-Enforce
}
elseif ($RequestUnlock) {
    Assert-Admin
    if (-not (Get-ScheduledTask -TaskName $Task -ErrorAction SilentlyContinue)) { Write-Host 'Grow Up is not installed.'; return }
    if (Test-Path $Unlock) {
        Write-Host 'An unlock is already pending:'
    } else {
        'requested' | Set-Content -Path $Unlock -Encoding ASCII
        Write-Log 'Unlock requested.'
        Start-ScheduledTask -TaskName $Task -ErrorAction SilentlyContinue
        Start-Sleep -Seconds 5
    }
    Show-Status
}
elseif ($CancelUnlock) {
    Assert-Admin
    Remove-Item $Unlock -Force -ErrorAction SilentlyContinue
    Write-Host 'Unlock request cancelled. Nice.'
    Start-ScheduledTask -TaskName $Task -ErrorAction SilentlyContinue
    Show-Status
}
else {
    Show-Status
}
