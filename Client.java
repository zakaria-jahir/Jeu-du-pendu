import java.io.*;
import java.net.*;
import java.util.Properties;
import java.util.Scanner;
/*
*
* @Auther Jahir Zakaria
*/
public class Client {

    private static String host;
    private static final int PORT = 5000;
    private static String nom;

    private static Socket socket;
    private static BufferedReader in;
    private static PrintWriter out;

    // Mémorisé dans un fichier : session_id, token, compteur de request_id
    private static final Properties memoire = new Properties();
    private static String fichier;

    public static void main(String[] args) throws Exception {
        host = (args.length > 0) ? args[0] : "127.0.0.1";
        Scanner clavier = new Scanner(System.in);


        System.out.print("Ton nom : ");
        nom = clavier.nextLine().trim().replace(" ", "_");
        fichier = ".pendu_" + nom + ".txt";
        charger();
        
        
        if (connecter()) {
            System.out.println("=== Partie reprise ===");
            String etat = requete("STATE", false);
            System.out.println("Serveur : " + etat);
            if (etat.startsWith("GAME_OVER")) nouvellePartie();
        } else {
            nouvellePartie();
        }

        System.out.println("Commandes : une lettre | /new | /etat | /perte X | /duel | /quitterduel | /quit");
        System.out.println("Ctrl+C = quitter SANS abandonner (la partie pourra être reprise)");

        while (true) {
            System.out.print("> ");
            if (!clavier.hasNextLine()) break;           
            String saisie = clavier.nextLine().trim();
            if (saisie.isEmpty()) continue;
            String bas = saisie.toLowerCase();

            String reponse;
            if (bas.equals("/new"))              { nouvellePartie(); continue; }
            else if (bas.equals("/etat"))        reponse = requete("STATE", false);
            else if (bas.equals("/duel"))        reponse = requete("DUEL", false);
            else if (bas.equals("/quitterduel")) reponse = requete("LEAVE_DUEL", false);
            else if (bas.equals("/quit"))        reponse = requete("QUIT", false);
            else if (bas.startsWith("/perte "))  reponse = requete("LETTER " + saisie.substring(7).trim(), true);
            else                                 reponse = requete("LETTER " + saisie, false);

            if (reponse == null) {
                System.out.println("La partie n'existe plus côté serveur. Nouvelle partie !");
                nouvellePartie();
                continue;
            }
            System.out.println("Serveur : " + reponse);

            if (reponse.startsWith("GAME_OVER") || reponse.startsWith("DUEL_OVER"))
                System.out.println("Partie finie. /quitterduel puis /new pour rejouer, /quit pour quitter.");
            if (reponse.startsWith("BYE")) {
                memoire.remove("session"); memoire.remove("token"); sauver();
                break;
            }
        }
        fermer();
        System.out.println("Fin.");
    }


    private static void nouvellePartie() throws IOException {
        String rep = requete("NEW_GAME", false);          // "CREATED <session> <token>"
        System.out.println("Serveur : " + rep);
        String[] p = rep.split(" ");
        if (p[0].equals("CREATED")) {
            memoire.setProperty("session", p[1]);
            memoire.setProperty("token", p[2]);
            sauver();
            System.out.println("Serveur : " + requete("STATE", false));
        }
    }

    /** Connexion TCP + HELLO, puis RESUME si une partie est mémorisée. Renvoie true si reprise. */
    private static boolean connecter() throws IOException {
        socket = new Socket();
        socket.connect(new InetSocketAddress(host, PORT), 5000);
        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
        out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"), true);
        System.out.println("[connecté à " + host + ":" + PORT + "]");

        System.out.println("Serveur : " + echange("HELLO " + nom));

        String sid = memoire.getProperty("session");
        if (sid == null) return false;
        String rep = echange("RESUME " + sid + " " + memoire.getProperty("token"));
        System.out.println("Serveur : " + rep);
        if (rep.startsWith("ERROR")) {
            memoire.remove("session"); memoire.remove("token"); sauver();
            return false;
        }
        return true;
    }

    /** Un aller-retour simple (sans reprise automatique). */
    private static String echange(String commande) throws IOException {
        long rid = prochainRid();
        out.println(rid + " " + commande);
        return lireReponse(rid);
    }


    private static String requete(String commande, boolean couperApresEnvoi) {
        long rid = prochainRid();
        String message = rid + " " + commande;
        for (int essai = 1; essai <= 5; essai++) {
            try {
                if (socket == null) {
                    boolean repris = connecter();
                    if (!repris && memoire.getProperty("session") == null && !commande.equals("NEW_GAME"))
                        return null;
                }
                out.println(message);
                if (out.checkError()) throw new IOException("envoi impossible");
                if (couperApresEnvoi) {
                    couperApresEnvoi = false;
                    socket.close();
                    throw new IOException("coupure simulée juste après l'envoi de " + message);
                }
                return lireReponse(rid);
            } catch (IOException e) {
                System.out.println("[connexion perdue : " + e.getMessage() + " — nouvel essai "
                        + essai + "/5 dans 2 s]");
                fermer();
                try { Thread.sleep(2000); } catch (InterruptedException ignored) { }
            }
        }
        System.out.println("Serveur injoignable. Relance le client plus tard pour reprendre la partie.");
        System.exit(1);
        return null;
    }

    /** Lit les lignes jusqu'à trouver la réponse qui porte notre request_id. */
    private static String lireReponse(long rid) throws IOException {
        while (true) {
            String ligne = in.readLine();
            if (ligne == null) throw new IOException("le serveur a fermé la connexion");
            if (ligne.startsWith(rid + " ")) {
                return ligne.substring((rid + " ").length());
            }
            System.out.println("[serveur] " + ligne);  // message non sollicité (ex. TIMEOUT)
        }
    }

    private static void fermer() {
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        socket = null;
    }

    private static long prochainRid() {
        long rid = Long.parseLong(memoire.getProperty("rid", "1"));
        memoire.setProperty("rid", String.valueOf(rid + 1));
        sauver();
        return rid;
    }

    private static void charger() {
        try (FileInputStream f = new FileInputStream(fichier)) { memoire.load(f); }
        catch (IOException ignored) { }
    }

    private static void sauver() {
        try (FileOutputStream f = new FileOutputStream(fichier)) { memoire.store(f, "pendu"); }
        catch (IOException e) { System.out.println("Impossible d'écrire " + fichier); }
    }
}
