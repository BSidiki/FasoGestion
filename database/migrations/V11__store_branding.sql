-- FasoGestion - V11 : personnalisation de l'apparence par l'entreprise (couleurs, logo, nom affiche, slogan)
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
--
-- Une ligne au plus par entreprise. Pas de ligne, ou une colonne NULL = apparence FasoGestion par defaut.
-- Le logo est garde DANS la base (pas de fichier a cote) : il suit donc les sauvegardes .fgbak et les
-- restaurations sans rien faire de plus, et il est servi aux postes du reseau local sans Internet.
-- Le controle du droit (SETTINGS_MANAGE) est fait par l'application ; la base garantit les formats.
-- V1 a V10 inchangees. Aucun nouveau code d'erreur.

CREATE TABLE store_branding (
  store_id       UUID PRIMARY KEY REFERENCES stores(id),
  display_name   VARCHAR(60),
  slogan         VARCHAR(120),
  primary_color  CHAR(7),
  accent_color   CHAR(7),
  ticket_message VARCHAR(200),
  logo           BYTEA,
  logo_mime      VARCHAR(20),
  updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_by     UUID,
  FOREIGN KEY (store_id, updated_by) REFERENCES users(store_id, id),
  CONSTRAINT ck_branding_primary CHECK (primary_color IS NULL OR primary_color ~ '^#[0-9a-f]{6}$'),
  CONSTRAINT ck_branding_accent  CHECK (accent_color IS NULL OR accent_color ~ '^#[0-9a-f]{6}$'),
  CONSTRAINT ck_branding_logo    CHECK ((logo IS NULL) = (logo_mime IS NULL)),
  CONSTRAINT ck_branding_mime    CHECK (logo_mime IS NULL OR logo_mime IN ('image/png','image/jpeg','image/webp')),
  -- 300 Ko : l'ecran reduit l'image avant l'envoi (quelques dizaines de Ko en pratique)
  CONSTRAINT ck_branding_logo_size CHECK (logo IS NULL OR octet_length(logo) BETWEEN 1 AND 307200),
  CONSTRAINT ck_branding_texts   CHECK (btrim(coalesce(display_name, 'x')) <> '' AND btrim(coalesce(slogan, 'x')) <> ''
                                        AND btrim(coalesce(ticket_message, 'x')) <> '')
);

COMMENT ON TABLE store_branding IS
  'Apparence choisie par l''entreprise ; absence de ligne ou NULL = apparence FasoGestion par defaut';

GRANT SELECT, INSERT, UPDATE, DELETE ON store_branding TO fasogestion_app;
