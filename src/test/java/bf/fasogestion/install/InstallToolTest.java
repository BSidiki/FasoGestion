package bf.fasogestion.install;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Outil de l'installateur Windows : sans base (le parcours complet est essaye sur Windows par le workflow). */
class InstallToolTest {

    @TempDir
    Path dir;

    @Test
    void preparerCreeLaConfigurationUneSeuleFois() throws Exception {
        InstallTool.prepare(dir, 55432, 8080);
        String first = Files.readString(dir.resolve(InstallTool.CONFIG));
        String superuser = Files.readString(dir.resolve(InstallTool.SUPERUSER_FILE));
        assertTrue(first.contains("url: jdbc:postgresql://localhost:55432/fasogestion"), first);
        assertTrue(first.contains("port: 8080"), first);
        assertEquals(24, superuser.length());

        InstallTool.prepare(dir, 1, 2);   // relance (mise a jour) : rien ne change
        assertEquals(first, Files.readString(dir.resolve(InstallTool.CONFIG)));
        assertEquals(superuser, Files.readString(dir.resolve(InstallTool.SUPERUSER_FILE)));

        InstallTool.LocalConfig cfg = InstallTool.readConfig(dir);
        assertEquals("jdbc:postgresql://localhost:55432/postgres", cfg.adminUrl());
        assertFalse(cfg.apiPassword().equals(cfg.ownerPassword()));
        assertTrue(first.contains("password: " + cfg.apiPassword() + "\n  flyway:"), "api d'abord, puis owner");
    }

    @Test
    void scriptDesComptesAvecMotsDePasseEchappes() throws Exception {
        String sql = InstallTool.psqlScript("install_roles.sql", Map.of("owner_pw", "a'b", "api_pw", "xyz"));
        assertTrue(sql.contains("ALTER ROLE fasogestion_owner PASSWORD 'a''b';"), sql);
        assertTrue(sql.contains("ALTER ROLE fasogestion_api   PASSWORD 'xyz';"), sql);
        assertFalse(sql.contains("\\set"));
        List<String> statements = InstallTool.splitStatements(sql);
        assertTrue(statements.get(0).startsWith("DO $$") && statements.get(0).endsWith("END $$;"), statements.get(0));
        assertTrue(statements.get(statements.size() - 1).startsWith("CREATE DATABASE fasogestion OWNER fasogestion_owner"));
    }

    @Test
    void scriptDuPremierAdministrateur() throws Exception {
        String sql = InstallTool.psqlScript("premier_administrateur.sql",
                Map.of("code", "WK", "nom", "Alimentation l'Etoile", "login", "admin", "hash", "$2a$10$abc"));
        assertTrue(sql.contains("VALUES ('WK', 'Alimentation l''Etoile')"), sql);
        assertTrue(sql.contains("'{bcrypt}' || '$2a$10$abc'"), sql);
        assertThrows(InstallTool.InstallException.class,
                () -> InstallTool.psqlScript("premier_administrateur.sql", Map.of("code", "WK")));
    }

    @Test
    void parametresLusPuisEffaces() throws Exception {
        Path p = dir.resolve("parametres.txt");
        Files.writeString(p, "﻿code= wk \r\nnom=Boutique Wend-Kuuni\r\nlogin=admin\r\nmotdepasse=a=b c\\d;é\r\n",
                StandardCharsets.UTF_8);
        Map<String, String> m = InstallTool.readParameters(p);
        assertEquals("WK", m.get("code"));
        assertEquals("Boutique Wend-Kuuni", m.get("nom"));
        assertEquals("a=b c\\d;é", m.get("motdepasse"));
        assertFalse(Files.exists(p), "le mot de passe ne reste pas sur le disque");

        Files.writeString(p, "code=WK\nnom=X\nlogin=admin\nmotdepasse=court\n", StandardCharsets.UTF_8);
        assertThrows(InstallTool.InstallException.class, () -> InstallTool.readParameters(p));
        assertFalse(Files.exists(p));
        Files.writeString(p, "code=W K\nnom=X\nlogin=admin\nmotdepasse=assez-long\n", StandardCharsets.UTF_8);
        assertThrows(InstallTool.InstallException.class, () -> InstallTool.readParameters(p));
    }
}
