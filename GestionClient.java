import java.io.*;
import java.net.*;

/*
 *
 * @Auther Jahir Zakaria
 */



public class GestionClient implements Runnable {

     static  int TIMEOUT_MS = 5 * 60 * 1000; // apres 5 min sans rien dire => déconnecter le client

    private final Socket socket;
    private final int numero;
    private PrintWriter out;

    private String joueur = null;
    private Session session = null;
    private Duel duel = null;

    public GestionClient(Socket socket, int numero) {
        this.socket = socket;
        this.numero = numero;
    }

    public String getJoueur() { return joueur; }

    private void log(String s) {
        System.out.println("[client " + numero + (joueur != null ? " " + joueur : "") + "] " + s);
    }

    private void envoyer(String ligneComplete) {
        out.println(ligneComplete);
        log("-> " + ligneComplete);
    }

    /** Ferme cette connexion  */
    void fermer() {
        try { socket.close(); } catch (IOException ignored) { }
    }

    @Override
    public void run() {
        try (Socket s = socket) {
            s.setSoTimeout(TIMEOUT_MS);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
            out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), "UTF-8"), true);

            String ligne;
            boolean continuer = true;
            while (continuer && (ligne = in.readLine()) != null) {
                ligne = ligne.trim();
                if (ligne.isEmpty()) continue;
                log("<- " + ligne);

                // Découpage : <request_id> <COMMANDE> [argument]
                String[] parts = ligne.split(" ", 3);
                long rid;
                try {
                    rid = Long.parseLong(parts[0]);
                } catch (NumberFormatException e) {
                    envoyer("0 ERROR INVALID_MESSAGE format attendu : <request_id> <COMMANDE> [arguments]");
                    continue;
                }
                String commande = parts.length > 1 ? parts[1].toUpperCase() : "";
                String argument = parts.length > 2 ? parts[2].trim() : "";

                try {
                    continuer = traiter(rid, commande, argument);
                } catch (ErreurJeu e) {
                    envoyer(rid + " ERROR " + e.getCode() + " " + e.getMessage());
                }
            }
        } catch (SocketTimeoutException e) {
            envoyer("0 ERROR TIMEOUT inactivite trop longue, partie reprenable avec RESUME");
        } catch (IOException e) {
            log("connexion perdue : " + e.getMessage());          // erreur de TRANSPORT
        } finally {
            // Déconnexion pendant un duel : l'adversaire gagne par forfait
            if (duel != null) quitterDuel("DECONNEXION");
            // Coupure : la partie n'est PAS supprimée, elle devient SUSPENDUE
            if (session != null && session.proprietaire == this) {
                session.suspendre();
                log("partie " + session.getId() + " -> " + session.getEtat()
                        + " (reprise possible pendant " + Serveur.TTL_SECONDES + " s)");
            }
            log("déconnecté.");
        }
    }

    /** Traite une requête. Renvoie false si la connexion doit être fermée. */
    private boolean traiter(long rid, String commande, String argument) throws ErreurJeu {
        if (duel != null && (commande.equals("LETTER") || commande.equals("STATE"))) {
            if (commande.equals("LETTER") && duel.getEtat() != Duel.Etat.TERMINE)
                duel.jouer(this, argument);
            envoyer(rid + " " + duel.ligne(this));
            return true;
        }
        switch (commande) {

            case "DUEL" -> {
                verifierIdentifie();
                if (duel != null && duel.getEtat() != Duel.Etat.TERMINE)
                    throw new ErreurJeu("INVALID_STATE", "vous etes deja dans un duel");
                // Entrer en duel met fin à la partie solo en cours
                if (session != null) {
                    session.abandonner();
                    Serveur.sessions.remove(session.getId());
                    session = null;
                }
                synchronized (Serveur.class) {
                    Duel attente = Serveur.duelEnAttente;
                    if (attente != null && attente.getCreateur() != this
                            && attente.getEtat() == Duel.Etat.ATTENTE) {
                        attente.rejoindre(this);
                        Serveur.duelEnAttente = null;
                        duel = attente;
                        log("rejoint le duel " + duel.getId());
                    } else {
                        duel = new Duel(this);                   // création : on attend un adversaire
                        Serveur.duelEnAttente = duel;
                        log("crée le duel " + duel.getId() + " et attend un adversaire");
                    }
                }
                envoyer(rid + " " + duel.ligne(this));
            }

            case "LEAVE_DUEL" -> {
                if (duel == null)
                    throw new ErreurJeu("INVALID_STATE", "vous n'etes dans aucun duel");
                quitterDuel("ABANDON");
                envoyer(rid + " DUEL_LEFT");
            }

            case "HELLO" -> {
                if (joueur != null)
                    throw new ErreurJeu("INVALID_STATE", "HELLO deja recu");
                if (argument.isEmpty() || argument.contains(" ") || argument.length() > 20)
                    throw new ErreurJeu("INVALID_MESSAGE", "usage : HELLO <nom> (sans espace, 20 caracteres max)");
                joueur = argument;
                envoyer(rid + " WELCOME " + joueur + " " + Serveur.TTL_SECONDES);
            }

            case "NEW_GAME" -> {
                verifierIdentifie();
                if (session != null && !session.estTerminee())
                    throw new ErreurJeu("INVALID_STATE", "une partie est deja en cours");
                if (session != null) Serveur.sessions.remove(session.getId());
                session = new Session(joueur, this);
                Serveur.sessions.put(session.getId(), session);
                // Le token est donné UNE SEULE FOIS, à la création
                envoyer(rid + " CREATED " + session.getId() + " " + session.getToken());
            }

            case "RESUME" -> {
                verifierIdentifie();
                if (session != null && session.getEtat() == Session.Etat.EN_COURS)
                    throw new ErreurJeu("INVALID_STATE", "une partie est deja en cours sur cette connexion");
                String[] p = argument.split(" ");
                if (p.length != 2)
                    throw new ErreurJeu("INVALID_MESSAGE", "usage : RESUME <session_id> <token>");

                Session s = Serveur.sessions.get(p[0]);
                if (s == null)
                    throw new ErreurJeu("UNKNOWN_SESSION", "session " + p[0] + " inconnue ou expiree");
                if (!s.getToken().equals(p[1]) || !s.getJoueur().equals(joueur))
                    throw new ErreurJeu("PLAYER_NOT_ALLOWED", "ce n'est pas votre partie (token ou joueur incorrect)");

                GestionClient ancienne = s.reprendre(this);
                if (ancienne != null && ancienne != this) {
                    log("ancienne connexion de la partie fermée");
                    ancienne.fermer();
                }
                session = s;
                Long dernier = s.dernierRid;
                envoyer(rid + " RESUMED " + s.getId() + " " + (dernier == null ? -1 : dernier));
            }

            case "LETTER" -> {
                verifierPartie();
                synchronized (session) {
                    // Requête déjà traitée (renvoyée après une coupure) : on ne la rejoue PAS
                    if (session.dernierRid != null && rid == session.dernierRid) {
                        log("request_id " + rid + " déjà traité -> même réponse renvoyée");
                        envoyer(session.derniereReponse);
                        return true;
                    }
                    if (session.dernierRid != null && rid < session.dernierRid)
                        throw new ErreurJeu("INVALID_MESSAGE", "request_id " + rid + " obsolete");

                    String reponse;
                    if (session.verifierTemps()) {
                        reponse = rid + " " + session.ligneFin();
                    } else {
                        try {
                            session.proposer(argument);
                            reponse = rid + " " + session.ligneCourante();
                        } catch (ErreurJeu e) {
                            reponse = rid + " ERROR " + e.getCode() + " " + e.getMessage();
                        }
                    }
                    session.dernierRid = rid;
                    session.derniereReponse = reponse;
                    envoyer(reponse);
                }
            }

            case "STATE" -> {
                verifierPartie();
                envoyer(rid + " " + session.ligneCourante());
            }

            case "QUIT" -> {
                if (session != null) {
                    session.abandonner();
                    Serveur.sessions.remove(session.getId());
                    session = null;
                }
                envoyer(rid + " BYE");
                return false;
            }

            default -> throw new ErreurJeu("INVALID_MESSAGE", "commande inconnue : " + commande);
        }
        return true;
    }

    private void quitterDuel(String raison) {
        synchronized (Serveur.class) {
            if (Serveur.duelEnAttente == duel) Serveur.duelEnAttente = null;
        }
        duel.quitter(this, raison);
        log("quitte le duel " + duel.getId() + " (" + raison + ")");
        duel = null;
    }

    private void verifierIdentifie() throws ErreurJeu {
        if (joueur == null)
            throw new ErreurJeu("INVALID_STATE", "envoyez d'abord HELLO <nom>");
    }

    private void verifierPartie() throws ErreurJeu {
        verifierIdentifie();
        if (session == null)
            throw new ErreurJeu("INVALID_STATE", "aucune partie : envoyez NEW_GAME ou RESUME");
        if (session.proprietaire != this)
            throw new ErreurJeu("PLAYER_NOT_ALLOWED", "partie reprise depuis une autre connexion");
    }
}
