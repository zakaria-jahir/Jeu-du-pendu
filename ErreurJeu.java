/*
 *
 * @Auther Jahir Zakaria
 */

public class ErreurJeu extends Exception {
    private final String code;

    public ErreurJeu(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() { return code; }
}
