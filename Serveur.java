import java.io.*;
import java.net.*;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;


/*
 *
 * @Auther Jahir Zakaria
 */

public class Serveur {


    public static final Map<String, Session> sessions = new ConcurrentHashMap<>();
    public static Duel duelEnAttente = null;
    public static int TTL_SECONDES = 60;

    public static void main(String[] args) throws IOException {
        int port = 5000;
        if (args.length > 0) TTL_SECONDES = Integer.parseInt(args[0]);
        if (args.length > 1) Session.DUREE_MAX_SECONDES = Integer.parseInt(args[1]);
        if (args.length > 2) GestionClient.TIMEOUT_MS = Integer.parseInt(args[2]) * 1000;

        demarrerNettoyeur();

        ServerSocket ecoute = new ServerSocket(port);
        System.out.println("Serveur en attente sur le port " + port
                + " (reprise possible pendant " + TTL_SECONDES + " s)...");

        int numero = 0;
        while (true) {
            Socket client = ecoute.accept();
            numero++;
            String version = (client.getInetAddress() instanceof Inet6Address) ? "IPv6" : "IPv4";
            System.out.println("Client " + numero + " connecté en " + version + " : "
                    + client.getInetAddress().getHostAddress());
            new Thread(new GestionClient(client, numero)).start();
        }
    }

    // supprimer les parties dont le chronométre est dépassé et les parties déconnectées depuis plus de TTL S
    private static void demarrerNettoyeur() {
        Thread t = new Thread(() -> {
            while (true) {
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                for (Session s : sessions.values()){
                    if(s.verifierTemps())
                        System.out.println("[chrono] session " + s.getId() + " :temps ecoule => PERDU");
                }
                long maintenant = System.currentTimeMillis();
                sessions.values().removeIf(s -> {
                    boolean expiree = s.estExpiree(maintenant, TTL_SECONDES);
                    if (expiree) System.out.println("[nettoyeur] session " + s.getId() + " expirée -> supprimée");
                    return expiree;
                });
            }
        });
        t.setDaemon(true);
        t.start();
    }
}
