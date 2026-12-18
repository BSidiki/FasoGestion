# Verifications apres installation (utilise par .github/workflows/installateur-windows.yml).
# Peut aussi servir sur un poste : powershell -ExecutionPolicy Bypass -File essai-ci.ps1 -Code WK -MotDePasse ...
param([string]$Code = 'CI', [string]$Login = 'admin', [Parameter(Mandatory = $true)][string]$MotDePasse, [int]$PortWeb = 8080)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

function Echec([string]$m) { Write-Host ('::error::' + $m); exit 1 }

foreach ($nom in @('FasoGestionBase', 'FasoGestion')) {
    $s = Get-Service -Name $nom -ErrorAction SilentlyContinue
    if (-not $s) { Echec ("service $nom absent") }
    if ($s.StartType -ne 'Automatic') { Echec ("service $nom : demarrage $($s.StartType)") }
    Write-Host ("service $nom : $($s.Status), $($s.StartType)")
}
$compte = (Get-CimInstance Win32_Service -Filter "Name='FasoGestion'").StartName
Write-Host ("compte du service FasoGestion : $compte")

if (-not (Get-NetFirewallRule -Name 'FasoGestion-Web' -ErrorAction SilentlyContinue)) { Echec 'regle de pare-feu absente' }

$ecoute = Get-NetTCPConnection -State Listen -LocalPort 55432 -ErrorAction SilentlyContinue
if (-not $ecoute) { Echec 'PostgreSQL n ecoute pas sur 55432' }
foreach ($e in $ecoute) {
    if ($e.LocalAddress -notin @('127.0.0.1', '::1')) { Echec ("PostgreSQL ecoute sur " + $e.LocalAddress) }
}
Write-Host 'PostgreSQL : port 55432, ce poste seulement'

$acl = (& icacls.exe (Join-Path $env:ProgramData 'FasoGestion\application-local.yml')) -join "`n"
if ($acl -match 'BUILTIN\\Users|BUILTIN\\Utilisateurs|Everyone|Tout le monde') { Echec ("configuration lisible par tous :`n" + $acl) }
Write-Host 'application-local.yml : protege'

$base = 'http://localhost:' + $PortWeb
$pret = $false
for ($i = 0; $i -lt 90 -and -not $pret; $i++) {
    try { $r = Invoke-WebRequest "$base/" -UseBasicParsing -TimeoutSec 5; $pret = $r.StatusCode -eq 200 } catch { Start-Sleep -Seconds 2 }
}
if (-not $pret) { Echec 'interface injoignable' }
if ($r.Content -notmatch 'FasoGestion') { Echec 'la page d accueil n est pas celle de FasoGestion' }
Write-Host 'interface : OK'

$corps = @{ storeCode = $Code; username = $Login; password = $MotDePasse } | ConvertTo-Json
$jeton = (Invoke-RestMethod -Method Post "$base/api/auth/login" -ContentType 'application/json' -Body $corps).token
if (-not $jeton) { Echec 'connexion refusee' }
$pv = Invoke-RestMethod "$base/api/store-locations" -Headers @{ Authorization = "Bearer $jeton" }
Write-Host ('connexion : OK (' + @($pv).Count + ' point(s) de vente)')

# depuis l'adresse reseau du poste, comme un telephone
$ip = Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' } |
    Select-Object -First 1 -ExpandProperty IPAddress
if ($ip) {
    $r2 = Invoke-WebRequest ('http://' + $ip + ':' + $PortWeb + '/') -UseBasicParsing -TimeoutSec 10
    Write-Host ("acces par l'adresse reseau http://$($ip):$PortWeb/ : $($r2.StatusCode)")
}
Write-Host 'Tout est en ordre.'
