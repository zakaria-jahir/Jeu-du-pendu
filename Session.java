import java.security.SecureRandom;



/**
 *  @Auther Jahir Zakaria
 *
 *
 * Une partie = une session. Le serveur est le seul &agrave; conna&icirc;tre le mot.
 * */
public class Session {

    public enum Etat { EN_COURS, SUSPENDUE, GAGNE, PERDU, ABANDONNE }

    public static final int MAX_ERREURS = 7;
    public static int DUREE_MAX_SECONDES = 60;
    private static final String[] MOTS = chargerMots("mots.txt");
    private static final SecureRandom HASARD = new SecureRandom();

    private final String id;
    private final String token;
    private final String joueur;
    private final String mot;
    private String lettres = "";
    private int erreurs = 0;
    private Etat etat = Etat.EN_COURS;
    private final long fin; // heure limite en milsed
    private boolean tempsEcoule = false;


    GestionClient proprietaire;
    long deconnecteeDepuis = 0;


    Long dernierRid = null;
    String derniereReponse = null;

    public Session(String joueur, GestionClient proprietaire) {
        this.id = String.format("S%08x", HASARD.nextInt());
        this.token = String.format("%016x", HASARD.nextLong());
        this.joueur = joueur;
        this.mot = MOTS[HASARD.nextInt(MOTS.length)];
        this.proprietaire = proprietaire;
        this.fin = System.currentTimeMillis() + DUREE_MAX_SECONDES * 1000L;
    }

    public static String motAuHasard() {
        return MOTS[HASARD.nextInt(MOTS.length)];
    }

    public String getId()     { return id; }
    public String getToken()  { return token; }
    public String getJoueur() { return joueur; }
    public synchronized Etat getEtat() { return etat; }

    public synchronized boolean estTerminee() {
        return etat == Etat.GAGNE || etat == Etat.PERDU || etat == Etat.ABANDONNE;
    }

    public synchronized boolean verifierTemps(){
        if ((etat == Etat.EN_COURS || etat == Etat.SUSPENDUE) && System.currentTimeMillis() >= fin){
            etat = Etat.PERDU;
            tempsEcoule = true;
            return true;
        }
        return false;
    }

    public synchronized  long secondesRestantes(){
        if (estTerminee()) return 0;
        return Math.max(0, (fin - System.currentTimeMillis()+ 999)/ 1000);
    }

    private static String[] chargerMots(String fichier) {
        try {
            String[] mots = java.nio.file.Files.readAllLines(java.nio.file.Path.of(fichier)).stream()
                    .map(String::trim)
                    .map(String::toUpperCase)
                    .filter(m -> m.matches("[A-Z]+"))
                    .toArray(String[]::new);
            if (mots.length > 0) return mots;
        } catch (java.io.IOException e) {
            System.out.println("[serveur] " + fichier + " introuvable : liste de mots par défaut");
        }
        return new String[] { "RESEAU", "SOCKET", "SERVEUR", "CLIENT", "PROTOCOLE" };
    }

    /** Règles du jeu */
    public synchronized void proposer(String texte) throws ErreurJeu {
        verifierTemps();
        if (etat != Etat.EN_COURS)
            throw new ErreurJeu("INVALID_STATE", "la partie est " + etat + (tempsEcoule ? "(temps ecoule)" : ""));
        texte = texte.trim().toUpperCase();
        if (texte.length() != 1 || texte.charAt(0) < 'A' || texte.charAt(0) > 'Z')
            throw new ErreurJeu("INVALID_LETTER", "une seule lettre A-Z est attendue");
        char c = texte.charAt(0);
        if (lettres.indexOf(c) >= 0)
            throw new ErreurJeu("INVALID_LETTER", "lettre " + c + " deja proposee");

        lettres += c;
        if (mot.indexOf(c) < 0) erreurs++;

        if (!masque().contains("_")) etat = Etat.GAGNE;
        else if (erreurs >= MAX_ERREURS) etat = Etat.PERDU;
    }

    public synchronized void abandonner() {
        if (etat == Etat.EN_COURS || etat == Etat.SUSPENDUE) etat = Etat.ABANDONNE;
    }

    /** Coupure réseau : EN_COURS -> SUSPENDUE. */
    public synchronized void suspendre() {
        proprietaire = null;
        deconnecteeDepuis = System.currentTimeMillis();
        if (etat == Etat.EN_COURS) etat = Etat.SUSPENDUE;
    }

    /** RESUME valide : SUSPENDUE -> EN_COURS. Renvoie l'ancienne connexion éventuelle. */
    public synchronized GestionClient reprendre(GestionClient nouvelle) {
        GestionClient ancienne = proprietaire;
        proprietaire = nouvelle;
        deconnecteeDepuis = 0;
        if (etat == Etat.SUSPENDUE) etat = Etat.EN_COURS;
        return ancienne;
    }

    public synchronized boolean estExpiree(long maintenant, int ttlSecondes) {
        return proprietaire == null && deconnecteeDepuis > 0
                && maintenant - deconnecteeDepuis > ttlSecondes * 1000L;
    }

    public synchronized String masque() {
        StringBuilder sb = new StringBuilder();
        for (char c : mot.toCharArray()) sb.append(lettres.indexOf(c) >= 0 ? c : '_');
        return sb.toString();
    }

    /** STATE <session> <motMasque> <erreurs>/<max> <lettres> <etat> <secondesRestantes> */
    public synchronized String ligneEtat() {
        return "STATE " + id + " " + masque() + " " + erreurs + "/" + MAX_ERREURS + " "
                + (lettres.isEmpty() ? "-" : lettres) + " " + etat + " " + secondesRestantes();
    }

    /** GAME_OVER <session> <resultat> <mot> <tempsEcoule>*/
    public synchronized String ligneFin() {
        return "GAME_OVER " + id + " " + etat + " " + mot + (tempsEcoule ? " TEMPS_ECOULE" : "");
    }

    public synchronized String ligneCourante() {
        verifierTemps();
        return estTerminee() ? ligneFin() : ligneEtat();
    }
}
