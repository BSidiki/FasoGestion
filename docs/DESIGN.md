# Identité visuelle de FasoGestion

## Principes
- **Vert émeraude** (confiance, argent qui pousse) + **or du Faso** (l'étoile du drapeau) comme accent.
- **Police Plus Jakarta Sans** embarquée dans l'application (paquet `@fontsource-variable/plus-jakarta-sans`, licence OFL) :
  aucune ressource Internet, l'application reste 100 % locale.
- **Icônes maison** (`frontend/src/app/shared/icon.ts`) : `<fg-icon name="cart" />`, trait de 24 px, couleur du texte.
- **Logo** : `<fg-logo />` (étoile dorée au-dessus de barres de croissance) ; aussi `frontend/public/favicon.svg`.
- **Thème clair / sombre** : bouton lune/soleil en haut à droite, choix gardé sur le poste (`core/theme.ts`).
  Par défaut, celui du système.

## Jetons (frontend/src/styles.css)
Toutes les couleurs passent par des variables CSS (`--primary`, `--surface`, `--text`, `--muted`, `--border`, `--danger`…).
Le thème sombre redéfinit ces variables sous `:root[data-theme='dark']`. Ne jamais écrire de couleur en dur dans un
écran : utiliser une variable, sinon le thème sombre **et la personnalisation** cassent.
Les couleurs de marque viennent toutes de la palette `--brand-50…900`, `--brand-rgb`, `--accent-*`, `--gold` :
le client peut les changer (voir `docs/PERSONNALISATION.md`). Logo + nom : `<fg-brand />`, jamais `<fg-logo />` seul. Les anciens noms (`--green`, `--red`, `--amber`…) restent
des alias.

## Composants réutilisables
| Classe | Usage |
|---|---|
| `.card` | bloc blanc arrondi avec ombre douce |
| `.tile`, `.tile-hero`, `.tile-icon` (+ `.c-blue`, `.c-violet`, `.c-rose`, `.c-amber`) | chiffres clés |
| `.qa`, `.qa-primary` | raccourcis d'accueil |
| `.btn`, `.btn.primary`, `.btn.ghost`, `.btn.small`, `.btn.big` | boutons |
| `.badge.s-<ETAT>`, `.pill`, `.trend.up/.down` | pastilles |
| `.banner.warn/.error` (avec `<fg-icon>` en premier enfant pour l'aligner) | bandeaux |
| `.tabs` | onglets en segments |

## Téléphone
Sous 900 px : menu latéral en tiroir, **barre du bas** (Accueil, Produits, bouton central Vendre, Rapports, Menu),
raccourcis d'accueil en 3 colonnes.
