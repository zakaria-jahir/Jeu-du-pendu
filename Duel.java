import java.security.SecureRandom;

/**
 * Extension A : un duel entre DEUX joueurs (course au mot).
 *
 *  - Les deux joueurs cherchent le MÊME mot, chacun de son côté et en même temps.
 *  - Chacun a ses propres lettres et ses propres erreurs : on ne voit pas les lettres de l'adversaire.
 *  - Le premier qui trouve le mot gagne.
 *  - Un joueur qui atteint 7 erreurs est éliminé ; l'autre continue.
 *  - Les deux éliminés, ou temps écoulé -> match NUL.
 *  - Abandon ou déconnexion -> l'adversaire gagne par forfait.
 *
 * Machine à états du duel :
 *   ATTENTE --(2e joueur)--> EN_COURS --(mot trouvé / 2 éliminés / temps / abandon)--> TERMINE
 */
public class Duel {

    public enum Etat { ATTENTE, EN_COURS, TERMINE }

    private static final SecureRandom HASARD = new SecureRandom();

    private final String id;
    private final String mot;                 // le même mot pour les deux joueurs
    private final GestionClient j1;           // le joueur qui a créé le duel
    private GestionClient j2;                 // le joueur qui l'a rejoint
    private final String nom1;
    private String nom2 = "-";

    // Progression SÉPARÉE de chaque joueur
    private String lettres1 = "", lettres2 = "";
    private int erreurs1 = 0, erreurs2 = 0;

    private Etat etat = Etat.ATTENTE;
    private long fin;                         // heure limite (chrono)

    private GestionClient gagnant = null;     // null = match nul
    private String raison = "";               // MOT_TROUVE, ERREURS, TEMPS, ABANDON, DECONNEXION, ANNULE

    public Duel(GestionClient createur) {
        this.id = String.format("D%06x", HASARD.nextInt(0x1000000));
        this.mot = Session.motAuHasard();
        this.j1 = createur;
        this.nom1 = createur.getJoueur();
    }

    public String getId() { return id; }
    public GestionClient getCreateur() { return j1; }
    public synchronized Etat getEtat() { verifierTemps(); return etat; }

    /** Association : le 2e joueur arrive, le duel commence pour les deux en même temps. */
    public synchronized void rejoindre(GestionClient c) {
        j2 = c;
        nom2 = c.getJoueur();
        etat = Etat.EN_COURS;
        fin = System.currentTimeMillis() + Session.DUREE_MAX_SECONDES * 1000L;
    }

    /** Un joueur propose une lettre pour SON mot (pas de tour : chacun joue à son rythme). */
    public synchronized void jouer(GestionClient c, String texte) throws ErreurJeu {
        verifierTemps();
        if (etat == Etat.ATTENTE)
            throw new ErreurJeu("INVALID_STATE", "en attente d'un adversaire");
        if (etat == Etat.TERMINE)
            throw new ErreurJeu("INVALID_STATE", "le duel est termine");

        boolean estJ1 = (c == j1);
        if ((estJ1 ? erreurs1 : erreurs2) >= Session.MAX_ERREURS)
            throw new ErreurJeu("INVALID_STATE", "vous avez atteint " + Session.MAX_ERREURS
                    + " erreurs, attendez la fin du duel");

        texte = texte.trim().toUpperCase();
        if (texte.length() != 1 || texte.charAt(0) < 'A' || texte.charAt(0) > 'Z')
            throw new ErreurJeu("INVALID_LETTER", "une seule lettre A-Z est attendue");
        char l = texte.charAt(0);
        String mesLettres = estJ1 ? lettres1 : lettres2;
        if (mesLettres.indexOf(l) >= 0)
            throw new ErreurJeu("INVALID_LETTER", "lettre " + l + " deja proposee");

        // On met à jour UNIQUEMENT la progression de ce joueur
        if (estJ1) lettres1 += l; else lettres2 += l;
        if (mot.indexOf(l) < 0) {
            if (estJ1) erreurs1++; else erreurs2++;
        }

        if (!masque(estJ1 ? lettres1 : lettres2).contains("_")) {
            terminer(c, "MOT_TROUVE");                     // le premier qui trouve gagne
        } else if (erreurs1 >= Session.MAX_ERREURS && erreurs2 >= Session.MAX_ERREURS) {
            terminer(null, "ERREURS");                     // les deux éliminés -> nul
        }
    }

    /** Abandon ou déconnexion d'un joueur : l'autre gagne par forfait. */
    public synchronized void quitter(GestionClient c, String pourquoi) {
        if (etat == Etat.EN_COURS) {
            terminer((c == j1) ? j2 : j1, pourquoi);
        } else if (etat == Etat.ATTENTE) {
            terminer(null, "ANNULE");                      // duel annulé avant d'avoir commencé
        }
    }

    private void verifierTemps() {
        if (etat == Etat.EN_COURS && System.currentTimeMillis() >= fin) terminer(null, "TEMPS");
    }

    private void terminer(GestionClient g, String pourquoi) {
        etat = Etat.TERMINE;
        gagnant = g;
        raison = pourquoi;
    }

    private String masque(String lettres) {
        StringBuilder sb = new StringBuilder();
        for (char m : mot.toCharArray()) sb.append(lettres.indexOf(m) >= 0 ? m : '_');
        return sb.toString();
    }

    /**
     * La réponse envoyée à UN joueur : il ne voit que SA progression
     * (de l'adversaire, seulement son nombre d'erreurs).
     *   DUEL_WAITING <id>
     *   DUEL_STATE <id> <monMasque> <mesErreurs>/<max> <mesLettres> <EN_JEU|ELIMINE> <adversaire> <erreursAdv> <secondes>
     *   DUEL_OVER <id> <GAGNE|PERDU|NUL> <mot> <raison>
     */
    public synchronized String ligne(GestionClient pourQui) {
        verifierTemps();
        boolean estJ1 = (pourQui == j1);

        if (etat == Etat.ATTENTE) return "DUEL_WAITING " + id;

        if (etat == Etat.EN_COURS) {
            String mesLettres = estJ1 ? lettres1 : lettres2;
            int mesErreurs = estJ1 ? erreurs1 : erreurs2;
            int erreursAdv = estJ1 ? erreurs2 : erreurs1;
            long secondes = Math.max(0, (fin - System.currentTimeMillis() + 999) / 1000);
            return "DUEL_STATE " + id + " " + masque(mesLettres) + " " + mesErreurs + "/" + Session.MAX_ERREURS + " "
                    + (mesLettres.isEmpty() ? "-" : mesLettres) + " "
                    + (mesErreurs >= Session.MAX_ERREURS ? "ELIMINE" : "EN_JEU") + " "
                    + (estJ1 ? nom2 : nom1) + " " + erreursAdv + " " + secondes;
        }

        String resultat = (gagnant == null) ? "NUL" : (gagnant == pourQui) ? "GAGNE" : "PERDU";
        return "DUEL_OVER " + id + " " + resultat + " " + mot + " " + raison;
    }
}