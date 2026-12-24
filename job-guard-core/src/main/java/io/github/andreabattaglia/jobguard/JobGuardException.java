package io.github.andreabattaglia.jobguard;

/**
 * Raised when the lock that keeps the jobs apart cannot be taken or released.
 */
public class JobGuardException extends Exception {

    private static final long serialVersionUID = 1L;

    public JobGuardException(String message, Throwable cause) {
        super(message, cause);
    }
}
