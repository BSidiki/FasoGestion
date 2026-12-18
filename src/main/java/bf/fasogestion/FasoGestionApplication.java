package bf.fasogestion;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class FasoGestionApplication {
    public static void main(String[] args) {
        // "java -jar fasogestion.jar installer ..." : outil de l'installateur Windows, sans demarrer le serveur
        if (args.length > 0 && "installer".equals(args[0])) {
            bf.fasogestion.install.InstallTool.main(java.util.Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        SpringApplication.run(FasoGestionApplication.class, args);
    }
}
