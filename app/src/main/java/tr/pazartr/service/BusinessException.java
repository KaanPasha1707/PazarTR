package tr.pazartr.service;

/** A business rule was violated (shown to the user as-is). Thrown inside tx(...) it forces ROLLBACK. */
public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
