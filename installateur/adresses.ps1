# FasoGestion : affiche les adresses a taper sur les telephones (raccourci "Adresse pour les telephones").
# Sans -Ouvrir : ecrit seulement les adresses (journal de l'installation).
param([int]$PortWeb = 8080, [switch]$Ouvrir)

$ips = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' -and $_.AddressState -eq 'Preferred' } |
    Select-Object -ExpandProperty IPAddress
$lignes = @(
    'FasoGestion : adresses de connexion',
    '===================================',
    '',
    'Sur cet ordinateur :',
    ('    http://localhost:' + $PortWeb + '/'),
    '',
    'Sur un telephone ou un autre ordinateur connecte au MEME Wi-Fi que cet ordinateur,',
    'ouvrir Chrome et taper :'
)
if ($ips) {
    foreach ($ip in $ips) { $lignes += ('    http://' + $ip + ':' + $PortWeb + '/') }
} else {
    $lignes += '    (aucun reseau detecte : connecter cet ordinateur au Wi-Fi ou au routeur de la boutique)'
}
$lignes += @(
    '',
    'Astuce : dans Chrome, menu (3 points) > "Ajouter a l''ecran d''accueil" pour avoir une icone FasoGestion.',
    'Si l''adresse ne marche plus apres un redemarrage de la box, rouvrir ce raccourci : l''adresse a pu changer.'
)

if ($Ouvrir) {
    $fichier = Join-Path $env:TEMP 'FasoGestion-adresses.txt'
    Set-Content -Path $fichier -Value $lignes -Encoding Ascii
    Start-Process notepad.exe $fichier
} else {
    $lignes
}
