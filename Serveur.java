import java.io.*;
import java.net.*;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class Serveur {


    public static final Map<String, Session> sessions = new ConcurrentHashMap<>();

    public static int TTL_SECONDES = 60;

    public static void main(String[] args) throws IOException {
        int port = 5000;
        if (args.length > 0) TTL_SECONDES = Integer.parseInt(args[0]);

        demarrerNettoyeur();

        ServerSocket ecoute = new ServerSocket(port);
        System.out.println("Serveur en attente sur le port " + port
                + " (reprise possible pendant " + TTL_SECONDES + " s)...");

        int numero = 0;
        while (true) {
            Socket client = ecoute.accept();
            numero++;
            System.out.println("Client " + numero + " connecté : " + client.getInetAddress());
            new Thread(new GestionClient(client, numero)).start();
        }
    }

    /** Thread qui supprime toutes les 5 s les parties déconnectées depuis plus de TTL secondes. */
    private static void demarrerNettoyeur() {
        Thread t = new Thread(() -> {
            while (true) {
                try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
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
