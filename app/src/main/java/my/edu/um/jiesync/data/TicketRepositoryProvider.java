package my.edu.um.jiesync.data;

/** Chooses which backend the operations screen uses. */
public final class TicketRepositoryProvider {

    /**
     * false = real Firebase (Firestore + Cloud Storage).
     * true  = in-memory sample data, no Firebase calls (handy if Firestore rules block you
     *         before the real login is merged, or as a backup for the video demo).
     */
    public static final boolean USE_DEMO_DATA = false;

    private TicketRepositoryProvider() {
    }

    public static TicketRepository get() {
        if (USE_DEMO_DATA) {
            return DemoTicketRepository.getInstance();
        }
        return new FirestoreTicketRepository();
    }
}
