# FasoGestion : configuration du poste, lancee par l'installateur (FasoGestion.iss) apres la copie des fichiers.
# Peut etre relancee sans risque (mise a jour, reparation) : rien n'est recree si cela existe deja.
#
#  1. dossier de donnees %ProgramData%\FasoGestion, accessible seulement aux administrateurs et aux services ;
#  2. mots de passe aleatoires (application-local.yml), jamais affiches ;
#  3. PostgreSQL embarque : base dans %ProgramData%\FasoGestion\base, port 55432, ecoute sur ce poste seulement,
#     service Windows "FasoGestionBase" ;
#  4. comptes, base, schema (Flyway) et, a la premiere installation, entreprise et premier administrateur ;
#  5. service Windows "FasoGestion" (serveur + interface), demarrage automatique ;
#  6. pare-feu : port 8080 ouvert pour les telephones et les autres postes du reseau local.
#
# Fichier volontairement en ASCII (Windows PowerShell 5.1).
param(
    [Parameter(Mandatory = $true)][string]$Programme,
    [string]$Donnees = (Join-Path $env:ProgramData 'FasoGestion'),
    [string]$Parametres = '',
    [int]$PortWeb = 8080,
    [int]$PortBase = 55432
)

$ErrorActionPreference = 'Stop'
$journaux = Join-Path $Donnees 'journaux'
New-Item -ItemType Directory -Force -Path $journaux | Out-Null
$journal = Join-Path $journaux ('installation-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.log')
Start-Transcript -Path $journal | Out-Null

function Etape([string]$texte) { Write-Output ('==> ' + $texte) }

# Lance un programme, affiche sa sortie dans le journal et s'arrete s'il echoue.
function Lancer([string]$exe, [string[]]$arguments) {
    $ancien = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'   # un message sur la sortie d'erreur n'est pas un echec
    & $exe @arguments 2>&1 | ForEach-Object { Write-Output ('    ' + $_) }
    $code = $LASTEXITCODE
    $ErrorActionPreference = $ancien
    if ($code -ne 0) { throw ((Split-Path $exe -Leaf) + ' a echoue (code ' + $code + ')') }
}

function PortOccupe([int]$port) {
    return [bool](Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue)
}

function AttendreService([string]$nom, [int]$secondes) {
    $svc = Get-Service -Name $nom
    $svc.WaitForStatus('Running', [TimeSpan]::FromSeconds($secondes))
}

$utilisateur = [System.Security.Principal.WindowsIdentity]::GetCurrent().User.Value
$java = Join-Path $Programme 'java\bin\java.exe'
$jar = Join-Path $Programme 'fasogestion.jar'
$pgBin = Join-Path $Programme 'pgsql\bin'
$base = Join-Path $Donnees 'base'
$motDePasseSuper = Join-Path $Donnees 'postgres-superutilisateur.txt'

try {
    Etape 'Dossier de donnees et droits d''acces'
    # SYSTEM, Administrateurs et le compte des services (NetworkService) seulement : les mots de passe de
    # application-local.yml ne sont pas lisibles par les autres comptes Windows du poste. Le compte qui installe
    # recoit un droit temporaire, car initdb s'execute avec des droits reduits.
    Lancer 'icacls.exe' @($Donnees, '/inheritance:r', '/grant:r',
        '*S-1-5-18:(OI)(CI)F', '*S-1-5-32-544:(OI)(CI)F', '*S-1-5-20:(OI)(CI)M', ('*' + $utilisateur + ':(OI)(CI)F'), '/Q')

    $premiereFois = -not (Test-Path (Join-Path $base 'PG_VERSION'))
    if ($premiereFois) {
        if (PortOccupe $PortWeb) { throw ('Le port ' + $PortWeb + ' est deja utilise par un autre programme sur ce poste.') }
        if (PortOccupe $PortBase) { throw ('Le port ' + $PortBase + ' est deja utilise par un autre programme sur ce poste.') }
    }

    Etape 'Mots de passe et configuration'
    Lancer $java @('-jar', $jar, 'installer', 'preparer', '--dossier', $Donnees,
        '--port-base', "$PortBase", '--port', "$PortWeb")

    if ($premiereFois) {
        Etape 'Creation de la base PostgreSQL'
        Lancer (Join-Path $pgBin 'initdb.exe') @('-D', $base, '-U', 'postgres', ('--pwfile=' + $motDePasseSuper),
            '--auth=scram-sha-256', '-E', 'UTF8', '--locale=C')
        $conf = @(
            '',
            '# --- FasoGestion ---',
            ('port = ' + $PortBase),
            "listen_addresses = 'localhost'",
            'max_connections = 50',
            'logging_collector = on',
            "log_directory = 'log'",
            'log_rotation_age = 7d',
            "timezone = 'Africa/Ouagadougou'"
        )
        Add-Content -Path (Join-Path $base 'postgresql.conf') -Value $conf -Encoding Ascii
    }

    if (-not (Get-Service -Name 'FasoGestionBase' -ErrorAction SilentlyContinue)) {
        Etape 'Service Windows FasoGestionBase (PostgreSQL)'
        Lancer (Join-Path $pgBin 'pg_ctl.exe') @('register', '-N', 'FasoGestionBase', '-U', 'NT AUTHORITY\NetworkService',
            '-D', $base, '-S', 'auto', '-w')
        Lancer 'sc.exe' @('description', 'FasoGestionBase', 'Base de donnees PostgreSQL de FasoGestion (ce poste seulement).')
    }
    Etape 'Demarrage de la base'
    Start-Service -Name 'FasoGestionBase'
    AttendreService 'FasoGestionBase' 120

    Etape 'Comptes, schema et premier administrateur'
    $argsBase = @('-jar', $jar, 'installer', 'base', '--dossier', $Donnees)
    if ($Parametres -ne '' -and (Test-Path $Parametres)) { $argsBase += @('--parametres', $Parametres) }
    Lancer $java $argsBase

    if (-not (Get-Service -Name 'FasoGestion' -ErrorAction SilentlyContinue)) {
        Etape 'Service Windows FasoGestion (serveur et interface)'
        Lancer (Join-Path $Programme 'FasoGestion.exe') @('install')
        Lancer 'sc.exe' @('config', 'FasoGestion', 'obj=', 'NT AUTHORITY\NetworkService', 'password=', '""')
    }

    Etape 'Pare-feu : acces depuis les telephones du reseau local'
    Get-NetFirewallRule -Name 'FasoGestion-Web' -ErrorAction SilentlyContinue | Remove-NetFirewallRule
    New-NetFirewallRule -Name 'FasoGestion-Web' -DisplayName 'FasoGestion (interface web)' `
        -Description 'Telephones et postes du reseau local de la boutique' `
        -Direction Inbound -Action Allow -Protocol TCP -LocalPort $PortWeb -Profile Any | Out-Null

    Etape 'Demarrage de FasoGestion'
    Start-Service -Name 'FasoGestion'
    $adresse = 'http://localhost:' + $PortWeb + '/'
    $pret = $false
    for ($i = 0; $i -lt 90 -and -not $pret; $i++) {
        Start-Sleep -Seconds 2
        try {
            $r = Invoke-WebRequest -Uri $adresse -UseBasicParsing -TimeoutSec 5
            $pret = ($r.StatusCode -eq 200)
        } catch { }
    }
    if (-not $pret) { throw ('FasoGestion ne repond pas sur ' + $adresse + ' : voir ' + $journaux) }

    Etape 'Adresses pour les telephones'
    & (Join-Path $Programme 'adresses.ps1') -PortWeb $PortWeb | ForEach-Object { Write-Output ('    ' + $_) }

    Etape 'Termine'
    $code = 0
} catch {
    Write-Output ('ERREUR : ' + $_.Exception.Message)
    $code = 1
} finally {
    # retire le droit temporaire du compte qui a installe
    & icacls.exe $Donnees /remove:g ('*' + $utilisateur) /Q 2>&1 | Out-Null
    if ($Parametres -ne '' -and (Test-Path $Parametres)) { Remove-Item -Force $Parametres }
    Stop-Transcript | Out-Null
}
exit $code
