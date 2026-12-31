package cip;

/** Koji tajmer je na kom pinu (F401 datasheet, tabela alternativnih funkcija). */
final class Pins {
    // port, pin, AF, tajmer, kanal (1-4; +8 je komplementarni izlaz)
    private static final String TABLE =
        "A8 1 1 1,A9 1 1 2,A10 1 1 3,A11 1 1 4,A7 1 1 9,B0 1 1 10,B1 1 1 11,B13 1 1 9,B14 1 1 10,B15 1 1 11," +
        "A0 1 2 1,A5 1 2 1,A15 1 2 1,A1 1 2 2,B3 1 2 2,A2 1 2 3,B10 1 2 3,A3 1 2 4," +
        "A6 2 3 1,B4 2 3 1,C6 2 3 1,A7 2 3 2,B5 2 3 2,C7 2 3 2,B0 2 3 3,C8 2 3 3,B1 2 3 4,C9 2 3 4," +
        "B6 2 4 1,B7 2 4 2,B8 2 4 3,B9 2 4 4,A0 2 5 1,A1 2 5 2,A2 2 5 3,A3 2 5 4," +
        "A2 3 9 1,A3 3 9 2,B8 3 10 1,B9 3 11 1";
    private static final int[] MAP = new int[3 * 16 * 4];

    static {
        for (String s : TABLE.split(",")) {
            String[] f = s.split(" ");
            int pin = (f[0].charAt(0) - 'A') * 16 + Integer.parseInt(f[0].substring(1));
            MAP[pin * 4 + Integer.parseInt(f[1])] = Integer.parseInt(f[2]) << 8 | Integer.parseInt(f[3]) - 1;
        }
    }

    /** Tajmer << 8 | kanal (od 0), ili 0. */
    static int timer(int port, int pin, int af) { return port > 2 || af > 3 ? 0 : MAP[(port * 16 + pin) * 4 + af]; }
}
