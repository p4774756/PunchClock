package mochadoom;

/**
 * Replaces System.exit(...) inside embedded Mocha Doom so quitting Doom
 * or encountering a fatal WAD/engine error never terminates SysHelper.
 */
public final class DoomExitException extends RuntimeException {
    private final int exitCode;

    public DoomExitException(int exitCode, String message) {
        super(message == null ? ("Doom exited with code " + exitCode) : message);
        this.exitCode = exitCode;
    }

    public int getExitCode() {
        return exitCode;
    }
}
