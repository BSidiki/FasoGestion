; FasoGestion : installateur Windows tout-en-un (Inno Setup 6). Fichier en UTF-8 avec BOM (accents).
; Ne pas compiler a la main : lancer installateur\construire.ps1, qui prepare le dossier build\ puis appelle ISCC.
;
; Contenu : serveur FasoGestion (interface comprise), Java 21 (Temurin JRE), PostgreSQL 17, WinSW (service).
; Rien n'est telecharge pendant l'installation ni pendant l'utilisation : Internet n'est pas necessaire.
;
; Installation silencieuse (tests automatiques, deploiement) :
;   FasoGestion-Installation-x.y.z.exe /VERYSILENT /SUPPRESSMSGBOXES /CODE=WK /NOM="Ma boutique" /LOGIN=admin /MOTDEPASSE=...
; Code de sortie 0 si tout est configure, 10 si la configuration du poste a echoue (voir le journal).

#ifndef AppVersion
  #define AppVersion "0.0.0"
#endif
#define AppName "FasoGestion"
#define BuildDir "build"

[Setup]
AppId={{6F0C5E2A-8B7D-4C55-9E2B-FA50C0E57101}
AppName={#AppName}
AppVersion={#AppVersion}
AppVerName={#AppName} {#AppVersion}
AppPublisher=FasoGestion
DefaultDirName={autopf}\FasoGestion
DefaultGroupName=FasoGestion
DisableProgramGroupPage=yes
DisableDirPage=auto
PrivilegesRequired=admin
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
OutputDir=sortie
OutputBaseFilename=FasoGestion-Installation-{#AppVersion}
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
UninstallDisplayName={#AppName}
CloseApplications=no
SetupLogging=yes

[Languages]
Name: "fr"; MessagesFile: "compiler:Languages\French.isl"

[InstallDelete]
; mise a jour : repartir de dossiers propres pour Java et PostgreSQL (les services sont arretes avant)
Type: filesandordirs; Name: "{app}\java"
Type: filesandordirs; Name: "{app}\pgsql"

[Files]
Source: "{#BuildDir}\fasogestion.jar"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#BuildDir}\FasoGestion.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#BuildDir}\FasoGestion.xml"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#BuildDir}\*.ps1"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#BuildDir}\java\*"; DestDir: "{app}\java"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "{#BuildDir}\pgsql\*"; DestDir: "{app}\pgsql"; Flags: ignoreversion recursesubdirs createallsubdirs

[INI]
Filename: "{app}\FasoGestion.url"; Section: "InternetShortcut"; Key: "URL"; String: "http://localhost:8080/"

[Icons]
Name: "{group}\FasoGestion"; Filename: "{app}\FasoGestion.url"
Name: "{autodesktop}\FasoGestion"; Filename: "{app}\FasoGestion.url"
Name: "{group}\Adresse pour les téléphones"; Filename: "{sys}\WindowsPowerShell\v1.0\powershell.exe"; \
  Parameters: "-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File ""{app}\adresses.ps1"" -Ouvrir"
Name: "{group}\Journaux FasoGestion"; Filename: "{commonappdata}\FasoGestion\journaux"
Name: "{group}\Désinstaller FasoGestion"; Filename: "{uninstallexe}"

[Run]
Filename: "http://localhost:8080/"; Description: "Ouvrir FasoGestion maintenant"; \
  Flags: shellexec postinstall nowait skipifsilent; Check: ConfigurationReussie

[UninstallRun]
Filename: "{sys}\WindowsPowerShell\v1.0\powershell.exe"; \
  Parameters: "-NoProfile -ExecutionPolicy Bypass -File ""{app}\desinstaller.ps1"" -Programme ""{app}"""; \
  Flags: runhidden waituntilterminated; RunOnceId: "ArretServices"

[UninstallDelete]
Type: files; Name: "{app}\FasoGestion.url"

[Messages]
fr.FinishedLabel=FasoGestion est installé et démarre automatiquement avec Windows.%n%nSur les téléphones (même Wi-Fi), utilisez l'adresse donnée par le raccourci « Adresse pour les téléphones » du menu Démarrer.

[Code]
var
  PageEntreprise: TInputQueryWizardPage;
  PageAdmin: TInputQueryWizardPage;
  Reussi: Boolean;
  CodeSortie: Integer;

function DejaInstalle: Boolean;
begin
  // fichier ecrit par l'outil d'installation des que l'entreprise existe dans la base
  Result := FileExists(ExpandConstant('{commonappdata}\FasoGestion\entreprise-creee.txt'));
end;

procedure InitializeWizard;
begin
  PageEntreprise := CreateInputQueryPage(wpSelectDir,
    'Votre entreprise', 'Ces informations créent votre entreprise dans FasoGestion.',
    'Le code entreprise est demandé à chaque connexion (2 à 30 lettres ou chiffres, sans espace, par exemple WK).');
  PageEntreprise.Add('Nom de l''entreprise ou de la boutique :', False);
  PageEntreprise.Add('Code entreprise :', False);
  PageEntreprise.Values[1] := 'BOUTIQUE';

  PageAdmin := CreateInputQueryPage(PageEntreprise.ID,
    'Premier administrateur', 'Ce compte a tous les droits : notez bien son mot de passe.',
    'Le mot de passe doit contenir au moins 8 caractères.');
  PageAdmin.Add('Identifiant :', False);
  PageAdmin.Add('Mot de passe :', True);
  PageAdmin.Add('Mot de passe (confirmation) :', True);
  PageAdmin.Values[0] := 'admin';
end;

function ShouldSkipPage(PageID: Integer): Boolean;
begin
  // mise a jour : l'entreprise existe deja, on garde tout
  Result := ((PageID = PageEntreprise.ID) or (PageID = PageAdmin.ID)) and DejaInstalle;
end;

function CodeValide(const S: String): Boolean;
var
  I: Integer;
  C: Char;
begin
  Result := (Length(S) >= 2) and (Length(S) <= 30);
  for I := 1 to Length(S) do
  begin
    C := S[I];
    if not (((C >= 'A') and (C <= 'Z')) or ((C >= 'a') and (C <= 'z')) or ((C >= '0') and (C <= '9'))) then
      Result := False;
  end;
end;

function NextButtonClick(CurPageID: Integer): Boolean;
begin
  Result := True;
  if CurPageID = PageEntreprise.ID then
  begin
    if Trim(PageEntreprise.Values[0]) = '' then
    begin
      MsgBox('Indiquez le nom de l''entreprise.', mbError, MB_OK);
      Result := False;
    end
    else if not CodeValide(Trim(PageEntreprise.Values[1])) then
    begin
      MsgBox('Le code entreprise doit contenir de 2 à 30 lettres ou chiffres, sans espace ni accent.', mbError, MB_OK);
      Result := False;
    end;
  end
  else if CurPageID = PageAdmin.ID then
  begin
    if Trim(PageAdmin.Values[0]) = '' then
    begin
      MsgBox('Indiquez l''identifiant de l''administrateur.', mbError, MB_OK);
      Result := False;
    end
    else if Length(PageAdmin.Values[1]) < 8 then
    begin
      MsgBox('Le mot de passe doit contenir au moins 8 caractères.', mbError, MB_OK);
      Result := False;
    end
    else if PageAdmin.Values[1] <> PageAdmin.Values[2] then
    begin
      MsgBox('Les deux mots de passe sont différents.', mbError, MB_OK);
      Result := False;
    end;
  end;
end;

procedure ArreterService(const Nom: String);
var
  Code: Integer;
begin
  Exec(ExpandConstant('{sys}\net.exe'), 'stop ' + Nom, '', SW_HIDE, ewWaitUntilTerminated, Code);
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  // mise a jour : liberer les fichiers du programme et de PostgreSQL
  ArreterService('FasoGestion');
  ArreterService('FasoGestionBase');
  Result := '';
end;

function Valeur(const Silencieux, Assistant: String): String;
begin
  if WizardSilent then Result := Silencieux else Result := Assistant;
end;

procedure EcrireParametres(const Fichier: String);
var
  Lignes: TArrayOfString;
begin
  SetArrayLength(Lignes, 4);
  Lignes[0] := 'code=' + Trim(Valeur(ExpandConstant('{param:CODE|}'), PageEntreprise.Values[1]));
  Lignes[1] := 'nom=' + Trim(Valeur(ExpandConstant('{param:NOM|}'), PageEntreprise.Values[0]));
  Lignes[2] := 'login=' + Trim(Valeur(ExpandConstant('{param:LOGIN|admin}'), PageAdmin.Values[0]));
  Lignes[3] := 'motdepasse=' + Valeur(ExpandConstant('{param:MOTDEPASSE|}'), PageAdmin.Values[1]);
  SaveStringsToUTF8File(Fichier, Lignes, False);
end;

procedure Configurer;
var
  Parametres, Arguments, Journal: String;
  Code: Integer;
begin
  Parametres := '';
  if not DejaInstalle then
  begin
    Parametres := ExpandConstant('{tmp}\parametres.txt');
    EcrireParametres(Parametres);
  end;
  Arguments := '-NoProfile -ExecutionPolicy Bypass -File "' + ExpandConstant('{app}\configurer.ps1') + '"'
    + ' -Programme "' + ExpandConstant('{app}') + '"';
  if Parametres <> '' then
    Arguments := Arguments + ' -Parametres "' + Parametres + '"';

  WizardForm.StatusLabel.Caption := 'Configuration de la base et du service FasoGestion (une à deux minutes)...';
  WizardForm.ProgressGauge.Style := npbstMarquee;
  try
    Reussi := Exec(ExpandConstant('{sys}\WindowsPowerShell\v1.0\powershell.exe'), Arguments, '',
      SW_HIDE, ewWaitUntilTerminated, Code) and (Code = 0);
  finally
    WizardForm.ProgressGauge.Style := npbstNormal;
    if Parametres <> '' then DeleteFile(Parametres);
  end;

  if not Reussi then
  begin
    CodeSortie := 10;
    Journal := ExpandConstant('{commonappdata}\FasoGestion\journaux');
    SuppressibleMsgBox('La configuration de FasoGestion n''a pas abouti.' + #13#10#13#10
      + 'Le détail se trouve dans le dossier :' + #13#10 + Journal + #13#10#13#10
      + 'Corrigez la cause indiquée à la fin du dernier fichier « installation-... » puis relancez cet installateur : '
      + 'il reprendra là où il s''est arrêté.', mbCriticalError, MB_OK, IDOK);
  end;
end;

procedure CurStepChanged(CurStep: TSetupStep);
begin
  if CurStep = ssPostInstall then Configurer;
end;

function ConfigurationReussie: Boolean;
begin
  Result := Reussi;
end;

function GetCustomSetupExitCode: Integer;
begin
  Result := CodeSortie;
end;
