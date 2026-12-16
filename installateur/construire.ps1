# FasoGestion : construit l'installateur Windows (installateur\sortie\FasoGestion-Installation-x.y.z.exe).
#
# A lancer sur un PC Windows de DEVELOPPEMENT (pas chez le commercant), depuis le dossier du clone git :
#     cd D:\FasoGestion
#     powershell -ExecutionPolicy Bypass -File installateur\construire.ps1
#
# Necessite : Java 21 (JDK) et Maven (comme pour "mvn spring-boot:run"), Inno Setup 6 (https://jrsoftware.org),
# et Internet pour le premier lancement (Node.js, Java embarque, PostgreSQL et WinSW sont telecharges puis gardes
# dans installateur\cache). Le programme installe chez le commercant, lui, n'a jamais besoin d'Internet.
#
# Fichier volontairement en ASCII (Windows PowerShell 5.1).
param(
    # Version des binaires PostgreSQL d'EnterpriseDB (meme famille que les installateurs officiels)
    [string]$VersionPostgres = '17.12-1',
    [string]$VersionWinSW = 'v2.12.0',
    [string]$Maven = 'mvn',
    # Reutiliser le jar deja construit (target\) au lieu de relancer Maven
    [switch]$SansCompilation,
    # Retelecharger Java, PostgreSQL et WinSW meme s'ils sont dans le cache
    [switch]$Rafraichir
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'   # Invoke-WebRequest est tres lent avec la barre de progression
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$ici = $PSScriptRoot
$racine = Split-Path $ici -Parent
$cache = Join-Path $ici 'cache'
$build = Join-Path $ici 'build'
New-Item -ItemType Directory -Force -Path $cache | Out-Null

function Etape([string]$texte) { Write-Host ('==> ' + $texte) -ForegroundColor Green }

function Telecharger([string]$url, [string]$nom) {
    $fichier = Join-Path $cache $nom
    if ($Rafraichir -or -not (Test-Path $fichier)) {
        Write-Host ('    telechargement ' + $url)
        Invoke-WebRequest -Uri $url -OutFile ($fichier + '.part') -UseBasicParsing
        Move-Item -Force ($fichier + '.part') $fichier
    }
    $sha = (Get-FileHash -Algorithm SHA256 $fichier).Hash
    Write-Host ('    ' + $nom + ' SHA256 ' + $sha)
    return $fichier
}

function Lancer([string]$exe, [string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) { throw ((Split-Path $exe -Leaf) + ' a echoue (code ' + $LASTEXITCODE + ')') }
}

# ---------------------------------------------------------------- 1. serveur + interface
$pom = [xml](Get-Content (Join-Path $racine 'pom.xml'))
$version = $pom.project.version -replace '-SNAPSHOT', ''
if (-not $SansCompilation) {
    Etape ('Construction du serveur et de l''interface (Maven, profil interface) - version ' + $version)
    Push-Location $racine
    try { Lancer $Maven @('-B', '-Pinterface', '-DskipTests', 'package') } finally { Pop-Location }
}
$jar = Get-ChildItem (Join-Path $racine 'target') -Filter 'fasogestion-backend-*.jar' |
    Where-Object { $_.Name -notlike '*.original' } | Select-Object -First 1
if (-not $jar) { throw 'jar introuvable dans target\ : lancer sans -SansCompilation' }

# ---------------------------------------------------------------- 2. composants embarques
Etape 'Composants embarques (cache : installateur\cache)'
$zipJava = Telecharger 'https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jre/hotspot/normal/eclipse?project=jdk' 'temurin-21-jre-windows-x64.zip'
$zipPg = Telecharger ('https://get.enterprisedb.com/postgresql/postgresql-' + $VersionPostgres + '-windows-x64-binaries.zip') ('postgresql-' + $VersionPostgres + '-windows-x64-binaries.zip')
$winsw = Telecharger ('https://github.com/winsw/winsw/releases/download/' + $VersionWinSW + '/WinSW-x64.exe') ('WinSW-' + $VersionWinSW + '-x64.exe')

# ---------------------------------------------------------------- 3. dossier build\
Etape 'Preparation du dossier build\'
if (Test-Path $build) { Remove-Item -Recurse -Force $build }
New-Item -ItemType Directory -Force -Path $build | Out-Null
$tmp = Join-Path $build '_tmp'
New-Item -ItemType Directory -Force -Path $tmp | Out-Null

# Java : le zip contient un seul dossier (jdk-21.x-jre)
Lancer "$env:SystemRoot\System32\tar.exe" @('-xf', $zipJava, '-C', $tmp)
$dossierJava = Get-ChildItem $tmp -Directory | Select-Object -First 1
Move-Item $dossierJava.FullName (Join-Path $build 'java')

# PostgreSQL : seulement bin, lib et share (pas pgAdmin, StackBuilder, documentation, en-tetes, symboles)
Lancer "$env:SystemRoot\System32\tar.exe" @('-xf', $zipPg, '-C', $tmp, 'pgsql/bin', 'pgsql/lib', 'pgsql/share')
Move-Item (Join-Path $tmp 'pgsql') (Join-Path $build 'pgsql')
Remove-Item -Recurse -Force $tmp
Get-ChildItem (Join-Path $build 'pgsql') -Recurse -Include '*.pdb', '*.lib' | Remove-Item -Force
foreach ($exe in @('initdb.exe', 'pg_ctl.exe', 'postgres.exe', 'psql.exe', 'pg_dump.exe', 'pg_restore.exe')) {
    if (-not (Test-Path (Join-Path $build ('pgsql\bin\' + $exe)))) { throw ('PostgreSQL incomplet : ' + $exe + ' absent') }
}
# Runtime Visual C++ a cote des programmes PostgreSQL (deploiement local autorise par Microsoft) :
# un Windows neuf ne l'a pas forcement.
foreach ($dll in @('vcruntime140.dll', 'vcruntime140_1.dll', 'msvcp140.dll')) {
    $cible = Join-Path $build ('pgsql\bin\' + $dll)
    $source = Join-Path "$env:SystemRoot\System32" $dll
    if (-not (Test-Path $cible) -and (Test-Path $source)) { Copy-Item $source $cible }
}

Copy-Item $jar.FullName (Join-Path $build 'fasogestion.jar')
Copy-Item $winsw (Join-Path $build 'FasoGestion.exe')
Copy-Item (Join-Path $ici 'FasoGestion.xml') $build
Copy-Item (Join-Path $ici '*.ps1') $build -Exclude 'construire.ps1', 'essai-ci.ps1'

# ---------------------------------------------------------------- 4. Inno Setup
Etape 'Compilation de l''installateur (Inno Setup)'
$iscc = @(
    (Join-Path ${env:ProgramFiles(x86)} 'Inno Setup 6\ISCC.exe'),
    (Join-Path $env:ProgramFiles 'Inno Setup 6\ISCC.exe'),
    (Join-Path $env:LOCALAPPDATA 'Programs\Inno Setup 6\ISCC.exe')
) | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $iscc) {
    $cmd = Get-Command 'iscc.exe' -ErrorAction SilentlyContinue
    if ($cmd) { $iscc = $cmd.Source } else { throw 'Inno Setup 6 introuvable : l''installer depuis https://jrsoftware.org/isdl.php' }
}
Lancer $iscc @('/Q', ('/DAppVersion=' + $version), (Join-Path $ici 'FasoGestion.iss'))

$sortie = Join-Path $ici ('sortie\FasoGestion-Installation-' + $version + '.exe')
$taille = [math]::Round((Get-Item $sortie).Length / 1MB, 1)
Etape ('Installateur pret : ' + $sortie + ' (' + $taille + ' Mo)')
