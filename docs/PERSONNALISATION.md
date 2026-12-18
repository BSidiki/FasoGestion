# Personnalisation de l'apparence

Menu **Administration > Personnalisation** (permission `SETTINGS_MANAGE`). Le client choisit :

| Réglage | Où il apparaît |
|---|---|
| Nom affiché | menu, écran de connexion, titre de l'onglet, tickets et impressions |
| Slogan | sous le nom (menu, connexion, tickets) |
| Logo (PNG, JPEG, WebP, SVG) | menu, connexion, icône de l'onglet, tickets, rapports imprimés |
| Couleur principale | boutons, liens, menu, tuiles, graphiques (thèmes clair **et** sombre) |
| Couleur d'accent | étoile, initiales, touches lumineuses |
| Message des tickets | bas du ticket de caisse (défaut : « Merci de votre visite ! ») |

Sans personnalisation, l'apparence FasoGestion d'origine est conservée **au pixel près** (vérifié par comparaison
de captures avant/après). Le bouton « Rétablir » y revient.

## Fonctionnement
- **Base** : table `store_branding` (migration V11), une ligne par entreprise ; pas de ligne = défaut. Le logo est
  dans la base (≤ 300 Ko) : il suit les sauvegardes `.fgbak` et les restaurations.
- **API** : `GET /api/branding` (tout utilisateur connecté), `PUT /api/branding` et `DELETE /api/branding`
  (`SETTINGS_MANAGE`, inscrits au journal d'audit). Le logo voyage en *data URL*.
- **Contrôles** (écran et serveur) : couleur principale assez foncée pour du texte blanc (contraste ≥ 3),
  accent assez clair (contraste ≥ 4,5 avec le noir), logo PNG/JPEG/WebP vérifié par ses premiers octets.
  L'écran réduit l'image à 320 px et convertit le SVG en PNG avant l'envoi.
- **Écran** (`core/branding.ts`) : à partir des deux couleurs, il recalcule les seules variables `--brand-*` et
  `--accent-*` de `styles.css` ; tout le reste en découle. La dernière apparence est gardée sur le poste
  (`localStorage`) : elle s'affiche dès le démarrage, écran de connexion compris, même sans réseau.
- **Aperçu en direct** : chaque changement s'applique à toute l'application avant l'enregistrement ; quitter
  l'écran sans enregistrer remet l'apparence enregistrée.

## Licence
Modifier ou rétablir la personnalisation demande une licence **active ou en période de grâce** (même règle que
le catalogue). Licence expirée ou absente : l'écran passe en lecture seule et la base refuse toute écriture
dans `store_branding` (trigger V12, erreur FG011, 403). L'apparence déjà enregistrée reste affichée.

## Limite connue
L'écran de connexion d'un poste qui ne s'est **jamais** connecté affiche FasoGestion : l'apparence n'est pas
servie sans connexion, pour ne pas révéler le nom des entreprises à qui tape un code au hasard.
