-- FasoGestion : creation des comptes PostgreSQL (a executer UNE fois, par l'administrateur / superutilisateur)
-- Utilisation : psql -U postgres -v owner_pw="'...'" -v api_pw="'...'" -f install_roles.sql
--
--  fasogestion_owner : proprietaire du schema. Utilise UNIQUEMENT par Flyway (spring.flyway.user).
--                      Pas superutilisateur, pas CREATEROLE (fasogestion_app est cree ici a l'avance).
--  fasogestion_app   : role de groupe NOLOGIN, recoit les droits definis par V5/V6.
--  fasogestion_api   : compte de connexion de Spring Boot (spring.datasource.username), membre de
--                      fasogestion_app, proprietaire de RIEN (sinon les droits de V5 ne s'appliquent pas).
\set ON_ERROR_STOP 1
DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'fasogestion_app')   THEN CREATE ROLE fasogestion_app NOLOGIN; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'fasogestion_owner') THEN CREATE ROLE fasogestion_owner LOGIN; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'fasogestion_api')   THEN CREATE ROLE fasogestion_api LOGIN; END IF;
END $$;
ALTER ROLE fasogestion_owner PASSWORD :owner_pw;
ALTER ROLE fasogestion_api   PASSWORD :api_pw;
GRANT fasogestion_app TO fasogestion_api;
-- Garde-fous cote serveur, en plus de ceux poses par Hikari (connection-init-sql)
ALTER ROLE fasogestion_api SET lock_timeout = '5s';
ALTER ROLE fasogestion_api SET idle_in_transaction_session_timeout = '30s';
CREATE DATABASE fasogestion OWNER fasogestion_owner ENCODING 'UTF8' TEMPLATE template0;
