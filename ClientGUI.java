import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.*;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


/*
 *
 * @Auther Jahir Zakaria
 */

public class ClientGUI extends JFrame {


    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private String host;
    private int port;
    private String nom;
    private final ExecutorService reseau = Executors.newSingleThreadExecutor();


    private final Properties memoire = new Properties();
    private String fichier;


    private String masque = "";
    private int erreurs = 0;
    private int maxErreurs = 7;
    private String lettres = "";
    private String etat = "";            // EN_COURS, GAGNE, PERDU...
    private String sessionId = "-";
    private long restant = -1;           // secondes restantes (données par le serveur)
    private boolean finDemandee = false;


    private final JTextField champHote = new JTextField("192.168.56.1", 13);
    private final JTextField champPort = new JTextField("5000", 5);
    private final JTextField champNom = new JTextField(10);
    private final JButton btnConnexion = new JButton("Se connecter");
    private final JLabel lblConnexion = new JLabel("Déconnecté");

    private final DessinPendu dessin = new DessinPendu();
    private final JLabel lblMot = new JLabel(" ", SwingConstants.CENTER);
    private final JLabel lblInfos = new JLabel(" ", SwingConstants.CENTER);
    private final JLabel lblMessage = new JLabel(" ", SwingConstants.CENTER);
    private final JLabel lblChrono = new JLabel(" ", SwingConstants.CENTER);
    // Compte à rebours AFFICHÉ (1 tic / seconde). Le serveur reste seul juge du temps.
    private final javax.swing.Timer minuteur = new javax.swing.Timer(1000, e -> tic());
    private final JLabel lblAide = new JLabel("Tape une lettre sur ton clavier pour jouer", SwingConstants.CENTER);
    private boolean jeuActif = false;    // true quand on peut jouer une lettre

    private final JButton btnNouvelle = new JButton("Nouvelle partie");
    private final JButton btnDuel = new JButton("Duel contre un joueur");



    private boolean enDuel = false;      // true pendant un duel
    private boolean elimine = false;
    private String adversaire = "";
    private int erreursAdv = 0;
    private boolean sondageEnCours = false;
    private boolean muet = false;        // n'écrit pas les sondages dans le journal
    private String dernierSondage = "";
    private final JButton btnQuitter = new JButton("Abandonner et quitter");

    private final JTextArea journal = new JTextArea(7, 60);

    public ClientGUI() {
        super("Jeu du pendu en réseau");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                // Fermer la fenêtre = quitter SANS abandonner
                fermer();
                System.exit(0);
            }
        });

        JPanel racine = new JPanel(new BorderLayout(10, 10));
        racine.setBorder(new EmptyBorder(10, 10, 10, 10));
        racine.add(construireBarreConnexion(), BorderLayout.NORTH);
        racine.add(construireZoneJeu(), BorderLayout.CENTER);
        racine.add(construireJournal(), BorderLayout.SOUTH);
        setContentPane(racine);

        installerClavierPhysique();
        minuteur.start();
        activerJeu(false);
        btnNouvelle.setEnabled(false);
        btnQuitter.setEnabled(false);
        btnDuel.setEnabled(false);

        pack();
        setLocationRelativeTo(null);
    }

    private JPanel construireBarreConnexion() {
        JPanel barre = new JPanel(new BorderLayout());
        barre.setBorder(new TitledBorder("Connexion"));
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        p.add(new JLabel("Serveur (IPv4, IPv6 ou nom) :"));
        p.add(champHote);
        p.add(new JLabel("Port :"));
        p.add(champPort);
        p.add(new JLabel("Nom :"));
        p.add(champNom);
        p.add(btnConnexion);
        lblConnexion.setForeground(Color.GRAY);
        lblConnexion.setBorder(new EmptyBorder(0, 10, 4, 0));
        barre.add(p, BorderLayout.CENTER);
        barre.add(lblConnexion, BorderLayout.SOUTH);

        btnConnexion.addActionListener(e -> seConnecter());
        champNom.addActionListener(e -> seConnecter());          // Entrée dans le champ nom
        return barre;
    }

    private JPanel construireZoneJeu() {
        JPanel zone = new JPanel(new BorderLayout(10, 10));

        dessin.setPreferredSize(new Dimension(260, 300));
        dessin.setBorder(BorderFactory.createLineBorder(new Color(0xCCCCCC)));
        zone.add(dessin, BorderLayout.WEST);

        JPanel droite = new JPanel();
        droite.setLayout(new BoxLayout(droite, BoxLayout.Y_AXIS));

        lblMot.setFont(new Font(Font.MONOSPACED, Font.BOLD, 40));
        lblMot.setAlignmentX(CENTER_ALIGNMENT);
        lblInfos.setFont(lblInfos.getFont().deriveFont(14f));
        lblInfos.setAlignmentX(CENTER_ALIGNMENT);
        lblMessage.setFont(lblMessage.getFont().deriveFont(Font.BOLD, 14f));
        lblMessage.setAlignmentX(CENTER_ALIGNMENT);
        lblChrono.setFont(new Font(Font.MONOSPACED, Font.BOLD, 22));
        lblChrono.setAlignmentX(CENTER_ALIGNMENT);

        lblAide.setFont(lblAide.getFont().deriveFont(Font.ITALIC, 14f));
        lblAide.setForeground(Color.GRAY);
        lblAide.setAlignmentX(CENTER_ALIGNMENT);
        dessin.setFocusable(true);           // reçoit le focus pour capter les touches du clavier

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
        actions.add(btnNouvelle);
        actions.add(btnDuel);
        actions.add(btnQuitter);
        actions.setAlignmentX(CENTER_ALIGNMENT);
        btnNouvelle.addActionListener(e -> executer(() -> {
            if (enDuel) {
                requete("LEAVE_DUEL", false);
                enDuel = false;
            }
            nouvellePartie();
        }));
        btnDuel.addActionListener(e -> demarrerDuel());
        btnQuitter.addActionListener(e -> quitter());

        droite.add(Box.createVerticalStrut(10));
        droite.add(lblChrono);
        droite.add(Box.createVerticalStrut(10));
        droite.add(lblMot);
        droite.add(Box.createVerticalStrut(10));
        droite.add(lblInfos);
        droite.add(Box.createVerticalStrut(10));
        droite.add(lblMessage);
        droite.add(Box.createVerticalStrut(15));
        droite.add(lblAide);
        droite.add(Box.createVerticalStrut(15));
        droite.add(actions);
        droite.add(Box.createVerticalStrut(6));
        zone.add(droite, BorderLayout.CENTER);
        return zone;
    }

    private JScrollPane construireJournal() {
        journal.setEditable(false);
        journal.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane sp = new JScrollPane(journal);
        sp.setBorder(new TitledBorder("Journal du protocole (messages échangés)"));
        return sp;
    }

    private void installerClavierPhysique() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(e -> {
            if (e.getID() != KeyEvent.KEY_TYPED) return false;
            if (getFocusOwner() instanceof JTextField) return false;   // on écrit dans un champ (IP, nom...)
            if (!jeuActif) return false;                               // pas de partie en cours
            char c = Character.toUpperCase(e.getKeyChar());
            if (c < 'A' || c > 'Z' || lettres.indexOf(c) >= 0) return false;   // pas une lettre ou déjà jouée
            jouer(c);
            return true;
        });
    }

    private void seConnecter() {
        nom = champNom.getText().trim().replace(" ", "_");
        if (nom.isEmpty()) { message("Entre ton nom avant de te connecter.", false); return; }
        host = champHote.getText().trim();
        try { port = Integer.parseInt(champPort.getText().trim()); }
        catch (NumberFormatException e) { message("Port invalide.", false); return; }

        fichier = ".pendu_" + nom + ".txt";
        memoire.clear();
        charger();
        btnConnexion.setEnabled(false);
        champHote.setEnabled(false); champPort.setEnabled(false); champNom.setEnabled(false);

        executer(() -> {
            if (connecter()) {                                 // partie sauvegardée reprise
                message("Partie reprise !", true);
                traiterReponse(requete("STATE", false));
                if (!etat.equals("EN_COURS")) nouvellePartie();
            } else {
                nouvellePartie();
            }
            SwingUtilities.invokeLater(() -> { btnNouvelle.setEnabled(true); btnQuitter.setEnabled(true); btnDuel.setEnabled(true); });
        });
    }

    void jouer(char lettre) {
        activerJeu(false);                                     // évite les doubles frappes
        message(" ", true);
        executer(() -> {
            String rep = requete("LETTER " + lettre, false);
            if (rep == null) {
                message(enDuel ? "Connexion perdue : le duel est perdu par forfait." : "La partie a expiré côté serveur : nouvelle partie.", false);
                enDuel = false;
                nouvellePartie();
                return;
            }
            traiterReponse(rep);
        });
    }

    private void demarrerDuel() {
        executer(() -> {
            String rep = requete("DUEL", false);
            if (rep != null && rep.startsWith("DUEL_")) {
                enDuel = true;
                elimine = false;
                etat = "";
                // la partie solo a été abandonnée par le serveur : plus rien à reprendre
                memoire.remove("session"); memoire.remove("token"); sauver();
            }
            traiterReponse(rep);
        });
    }

    private void nouvellePartie() throws IOException {
        String rep = requete("NEW_GAME", false);              // "CREATED <session> <token>"
        String[] p = rep.split(" ");
        if (p[0].equals("CREATED")) {
            memoire.setProperty("session", p[1]);
            memoire.setProperty("token", p[2]);
            sauver();
            message("Nouvelle partie !", true);
            traiterReponse(requete("STATE", false));
        } else {
            traiterReponse(rep);
        }
    }

    private void quitter() {
        int ok = JOptionPane.showConfirmDialog(this, "Abandonner la partie et quitter ?",
                "Quitter", JOptionPane.YES_NO_OPTION);
        if (ok != JOptionPane.YES_OPTION) return;
        executer(() -> {
            requete("QUIT", false);
            memoire.remove("session"); memoire.remove("token"); sauver();
            fermer();
            System.exit(0);
        });
    }


    // Lecture des réponses du serveur -> mise à jour de l'état affiché
    private void traiterReponse(String rep) {
        if (rep == null) return;
        String[] p = rep.split(" ", 3);
        switch (p[0]) {
            case "STATE" -> {          // STATE <session> <masque> <e>/<max> <lettres> <etat> <secondes>
                String[] f = rep.split(" ");
                sessionId = f[1];
                masque = f[2];
                String[] em = f[3].split("/");
                erreurs = Integer.parseInt(em[0]);
                maxErreurs = Integer.parseInt(em[1]);
                lettres = f[4].equals("-") ? "" : f[4];
                etat = f[5];
                restant = (f.length > 6) ? Long.parseLong(f[6]) : -1;   // chronomètre
                finDemandee = false;
            }
            case "GAME_OVER" -> {      // GAME_OVER <session> <GAGNE|PERDU> <mot> [TEMPS_ECOULE]
                String[] f = rep.split(" ");
                sessionId = f[1];
                etat = f[2];
                masque = f[3];
                restant = 0;
                boolean tempsEcoule = f.length > 4 && f[4].equals("TEMPS_ECOULE");
                if (etat.equals("PERDU") && !tempsEcoule) erreurs = maxErreurs;
                if (tempsEcoule) message("Temps écoulé ! Le mot était " + f[3], false);
                else message(etat.equals("GAGNE") ? "Gagné ! Le mot était " + f[3]
                        : "Perdu... Le mot était " + f[3], etat.equals("GAGNE"));
            }
            case "DUEL_WAITING" -> {
                sessionId = p[1];
                etat = "ATTENTE";
                masque = ""; lettres = ""; erreurs = 0; restant = -1;
                message("Duel créé : en attente d'un adversaire...", true);
            }
            case "DUEL_STATE" -> {     // DUEL_STATE <id> <monMasque> <e>/<max> <mesLettres> <EN_JEU|ELIMINE> <adv> <erreursAdv> <secondes>
                String[] f = rep.split(" ");
                boolean debut = !etat.equals("EN_COURS");
                boolean avant = elimine;
                sessionId = f[1];
                masque = f[2];
                String[] em = f[3].split("/");
                erreurs = Integer.parseInt(em[0]);
                maxErreurs = Integer.parseInt(em[1]);
                lettres = f[4].equals("-") ? "" : f[4];
                elimine = f[5].equals("ELIMINE");
                adversaire = f[6];
                erreursAdv = Integer.parseInt(f[7]);
                restant = Long.parseLong(f[8]);
                etat = "EN_COURS";
                finDemandee = false;
                if (debut)
                    message("Duel contre " + adversaire + " : trouve le mot avant lui !", true);
                else if (elimine && !avant)
                    message(maxErreurs + " erreurs : tu es éliminé, attends la fin du duel...", false);
            }
            case "DUEL_OVER" -> {      // DUEL_OVER <id> <GAGNE|PERDU|NUL> <mot> <raison>
                String[] f = rep.split(" ");
                sessionId = f[1];
                etat = f[2];
                masque = f[3];
                restant = 0;
                String explication = switch (f[4]) {
                    case "MOT_TROUVE" -> etat.equals("GAGNE") ? "tu as trouvé le mot en premier"
                            : adversaire + " a trouvé le mot en premier";
                    case "ERREURS" -> "les deux joueurs ont atteint " + maxErreurs + " erreurs";
                    case "TEMPS" -> "temps écoulé, personne n'a trouvé le mot";
                    case "ABANDON" -> "abandon de l'adversaire";
                    case "DECONNEXION" -> "adversaire déconnecté";
                    default -> "duel annulé";
                };
                String resultat = etat.equals("GAGNE") ? "Tu gagnes le duel"
                        : etat.equals("PERDU") ? "Tu perds le duel" : "Match nul";
                message(resultat + " (" + explication + "). Le mot était " + f[3], etat.equals("GAGNE"));
            }
            case "ERROR" -> {          // ERROR <CODE> <description>
                message(p[1] + " : " + (p.length > 2 ? p[2] : ""), false);
            }
            default -> { }
        }
        SwingUtilities.invokeLater(this::rafraichir);
    }

    /** Met l'interface en accord avec l'état  */
    private void rafraichir() {
        lblMot.setText(String.join(" ", masque.split("")));
        String lettresTxt = lettres.isEmpty() ? "-" : String.join(" ", lettres.split(""));
        if (enDuel && etat.equals("ATTENTE"))
            lblInfos.setText("Duel " + sessionId + " : en attente d'un adversaire");
        else if (enDuel)
            lblInfos.setText("Duel contre " + adversaire + "   Tes erreurs : " + erreurs + "/" + maxErreurs
                    + "   Erreurs de " + adversaire + " : " + erreursAdv + "/" + maxErreurs
                    + "   Tes lettres : " + lettresTxt);
        else
            lblInfos.setText("Erreurs : " + erreurs + "/" + maxErreurs
                    + "     Lettres : " + lettresTxt
                    + "     Session : " + sessionId + " (" + etat + ")");
        dessin.maj(erreurs, etat);
        // En duel, on ne peut jouer que pendant SON tour
        activerJeu(etat.equals("EN_COURS") && (!enDuel || !elimine));
        boolean duelActif = enDuel && (etat.equals("EN_COURS") || etat.equals("ATTENTE"));
        btnDuel.setEnabled(!duelActif && socket != null);
        btnNouvelle.setText(duelActif ? "Quitter le duel" : "Nouvelle partie");
        afficherChrono();
    }

    /** Appelé chaque seconde par le minuteur Swing. */
    private void tic() {
        if (enDuel && !sondageEnCours && (etat.equals("ATTENTE") || etat.equals("EN_COURS"))) {
            sondageEnCours = true;
            executer(() -> {
                try {
                    muet = true;
                    String rep = requete("STATE", false);
                    muet = false;
                    if (rep == null) {
                        enDuel = false;
                        message("Connexion perdue : le duel est perdu par forfait.", false);
                        nouvellePartie();
                    } else {
                        String cle = rep.startsWith("DUEL_STATE") ? rep.substring(0, rep.lastIndexOf(' ')) : rep;
                        if (!cle.equals(dernierSondage)) journal("← (état du duel) " + rep);
                        dernierSondage = cle;
                        traiterReponse(rep);
                    }
                } finally {
                    muet = false;
                    sondageEnCours = false;
                }
            });
        }
        if (!etat.equals("EN_COURS") || restant < 0) return;
        if (restant > 0) restant--;
        afficherChrono();
        if (restant == 0 && !finDemandee) {
            finDemandee = true;
            executer(() -> traiterReponse(requete("STATE", false)));
        }
    }

    private void afficherChrono() {
        if (restant < 0) { lblChrono.setText(" "); return; }
        lblChrono.setText(String.format("⏱ %d:%02d", restant / 60, restant % 60));
        lblChrono.setForeground(restant <= 10 ? new Color(0xB3261E) : Color.DARK_GRAY);
    }

    private void activerJeu(boolean actif) {
        jeuActif = actif;
        lblAide.setVisible(actif);
        if (actif) dessin.requestFocusInWindow();
    }

    private void message(String texte, boolean positif) {
        SwingUtilities.invokeLater(() -> {
            lblMessage.setText(texte);
            lblMessage.setForeground(positif ? new Color(0x1B7F3B) : new Color(0xB3261E));
        });
    }

    private void journal(String ligne) {
        SwingUtilities.invokeLater(() -> {
            journal.append(ligne + "\n");
            journal.setCaretPosition(journal.getDocument().getLength());
        });
    }

    /** Lance une tâche réseau dans le thread réseau, et affiche les erreurs proprement. */
    private void executer(TacheReseau t) {
        reseau.submit(() -> {
            try {
                t.run();
            } catch (Exception e) {
                message("Erreur : " + e.getMessage(), false);
                SwingUtilities.invokeLater(() -> {
                    lblConnexion.setText("Déconnecté");
                    lblConnexion.setForeground(Color.GRAY);
                    btnConnexion.setEnabled(true);
                    champHote.setEnabled(true); champPort.setEnabled(true); champNom.setEnabled(true);
                });
            }
        });
    }

    @FunctionalInterface
    private interface TacheReseau { void run() throws Exception; }



    /** Connexion TCP (IPv4 ou IPv6) + HELLO, puis RESUME si une partie est mémorisée. */
    private boolean connecter() throws IOException {
        InetAddress[] adresses = InetAddress.getAllByName(host.replace("[", "").replace("]", ""));
        IOException derniere = null;
        socket = null;
        for (InetAddress a : adresses) {
            try {
                Socket s = new Socket();
                s.connect(new InetSocketAddress(a, port), 5000);
                socket = s;
                String version = (a instanceof Inet6Address) ? "IPv6" : "IPv4";
                String texte = "Connecté en " + version + " à " + a.getHostAddress();
                journal("[" + texte + "]");
                SwingUtilities.invokeLater(() -> {
                    lblConnexion.setText(texte);
                    lblConnexion.setForeground(new Color(0x1B7F3B));
                });
                break;
            } catch (IOException e) {
                derniere = e;
            }
        }
        if (socket == null) throw (derniere != null) ? derniere : new IOException("aucune adresse pour " + host);

        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
        out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"), true);

        echange("HELLO " + nom);
        String sid = memoire.getProperty("session");
        if (sid == null) return false;
        String rep = echange("RESUME " + sid + " " + memoire.getProperty("token"));
        if (rep.startsWith("ERROR")) {                         // UNKNOWN_SESSION / PLAYER_NOT_ALLOWED
            message("Ancienne partie impossible à reprendre (" + rep.split(" ")[1] + ")", false);
            memoire.remove("session"); memoire.remove("token"); sauver();
            return false;
        }
        return true;
    }

    private String echange(String commande) throws IOException {
        long rid = prochainRid();
        envoyer(rid + " " + commande);
        return lireReponse(rid);
    }


    private String requete(String commande, boolean couperApresEnvoi) throws IOException {
        long rid = prochainRid();
        String message = rid + " " + commande;
        for (int essai = 1; essai <= 5; essai++) {
            try {
                if (socket == null) {
                    boolean repris = connecter();
                    if (!repris && memoire.getProperty("session") == null && !commande.equals("NEW_GAME"))
                        return null;
                }
                envoyer(message);
                if (out.checkError()) throw new IOException("envoi impossible");
                if (couperApresEnvoi) {
                    couperApresEnvoi = false;
                    socket.close();
                    throw new IOException("coupure simulée juste après l'envoi");
                }
                return lireReponse(rid);
            } catch (IOException e) {
                journal("[connexion perdue : " + e.getMessage() + " — nouvel essai " + essai + "/5 dans 2 s]");
                message("Connexion perdue, reconnexion...", false);
                fermer();
                try { Thread.sleep(2000); } catch (InterruptedException ignored) { }
            }
        }
        throw new IOException("serveur injoignable");
    }

    private void envoyer(String ligne) {
        out.println(ligne);
        if (!muet) journal("→ " + ligne);
    }

    private String lireReponse(long rid) throws IOException {
        while (true) {
            String ligne = in.readLine();
            if (ligne == null) throw new IOException("le serveur a fermé la connexion");
            if (!muet) journal("← " + ligne);
            if (ligne.startsWith(rid + " ")) {
                String rep = ligne.substring((rid + " ").length());
                if (ligne.contains("RESUMED")) journal("   (partie reprise, dernier request_id traité : "
                        + rep.split(" ")[2] + ")");
                return rep;
            }
        }
    }

    private void fermer() {
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        socket = null;
    }

    private long prochainRid() {
        long rid = Long.parseLong(memoire.getProperty("rid", "1"));
        memoire.setProperty("rid", String.valueOf(rid + 1));
        sauver();
        return rid;
    }

    private void charger() {
        try (FileInputStream f = new FileInputStream(fichier)) { memoire.load(f); }
        catch (IOException ignored) { }
    }

    private void sauver() {
        try (FileOutputStream f = new FileOutputStream(fichier)) { memoire.store(f, "pendu"); }
        catch (IOException ignored) { }
    }

    static class DessinPendu extends JPanel {
        private int erreurs = 0;
        private String etat = "";

        void maj(int erreurs, String etat) {
            this.erreurs = erreurs;
            this.etat = etat;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int w = getWidth(), h = getHeight();
            int x0 = w / 2 - 80, sol = h - 30;

            g.setColor(new Color(0x6B4F2A));
            if (erreurs >= 1) {                                       // 1 : potence
                g.drawLine(x0 - 30, sol, x0 + 90, sol);
                g.drawLine(x0, sol, x0, 30);
                g.drawLine(x0, 30, x0 + 110, 30);
                g.drawLine(x0, 70, x0 + 40, 30);
            }
            if (erreurs >= 2) g.drawLine(x0 + 110, 30, x0 + 110, 60); // 2 : corde

            Color corps = etat.equals("PERDU") ? new Color(0xB3261E) : Color.DARK_GRAY;
            g.setColor(corps);
            int cx = x0 + 110;
            if (erreurs >= 3) g.drawOval(cx - 20, 60, 40, 40);       // 3 : tête
            if (erreurs >= 4) g.drawLine(cx, 100, cx, 170);           // 4 : corps
            if (erreurs >= 5) {                                       // 5 : bras
                g.drawLine(cx, 115, cx - 30, 145);
                g.drawLine(cx, 115, cx + 30, 145);
            }
            if (erreurs >= 6) g.drawLine(cx, 170, cx - 25, 215);      // 6 : jambe gauche
            if (erreurs >= 7) g.drawLine(cx, 170, cx + 25, 215);      // 7 : jambe droite

            if (etat.equals("GAGNE")) {
                g.setColor(new Color(0x1B7F3B));
                g.setFont(getFont().deriveFont(Font.BOLD, 22f));
                g.drawString("Sauvé !", w / 2 - 40, h / 2);
            }
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            ClientGUI f = new ClientGUI();
            if (args.length > 0) f.champHote.setText(args[0]);
            f.setVisible(true);
        });
    }
}