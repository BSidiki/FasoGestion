-- FasoGestion - V12 : la personnalisation de l'apparence demande une licence valide
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
--
-- Creer, modifier ou effacer la personnalisation (store_branding, V11) suit la meme regle que le catalogue :
-- licence ACTIVE ou en periode de grace (niveau COMMERCIAL de fn_require_license, V6). Licence expiree ou
-- absente : refus FG011. L'apparence deja enregistree reste affichee (lecture toujours permise).
-- V1 a V11 inchangees. Aucun nouveau code d'erreur.

CREATE FUNCTION trg_license_branding() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  PERFORM fn_require_license(COALESCE(NEW.store_id, OLD.store_id), 'COMMERCIAL', 'personnalisation');
  RETURN COALESCE(NEW, OLD);
END $$;

ALTER FUNCTION trg_license_branding() SECURITY DEFINER SET search_path = public, pg_temp;
REVOKE EXECUTE ON FUNCTION trg_license_branding() FROM PUBLIC;

CREATE TRIGGER store_branding_license BEFORE INSERT OR UPDATE OR DELETE ON store_branding
  FOR EACH ROW EXECUTE FUNCTION trg_license_branding();
