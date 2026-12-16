# FasoGestion : appele par le desinstallateur. Arrete et supprime les services et la regle de pare-feu.
# Les DONNEES (%ProgramData%\FasoGestion : base, configuration, journaux) sont GARDEES : une reinstallation
# retrouve tout. Pour tout effacer, supprimer ce dossier a la main apres la desinstallation.
param([Parameter(Mandatory = $true)][string]$Programme)
$ErrorActionPreference = 'Continue'

if (Get-Service -Name 'FasoGestion' -ErrorAction SilentlyContinue) {
    Stop-Service -Name 'FasoGestion' -Force -ErrorAction SilentlyContinue
    & (Join-Path $Programme 'FasoGestion.exe') uninstall
}
if (Get-Service -Name 'FasoGestionBase' -ErrorAction SilentlyContinue) {
    Stop-Service -Name 'FasoGestionBase' -Force -ErrorAction SilentlyContinue
    & (Join-Path $Programme 'pgsql\bin\pg_ctl.exe') unregister -N FasoGestionBase
}
Get-NetFirewallRule -Name 'FasoGestion-Web' -ErrorAction SilentlyContinue | Remove-NetFirewallRule
exit 0
