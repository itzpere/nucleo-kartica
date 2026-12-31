package cip;

/** Jedna periferija. Adrese su pomeraji od njenog pocetka, uvek deljive sa 4. */
abstract class Device {
    final Mcu mcu;
    Device(Mcu mcu) { this.mcu = mcu; }
    abstract int read(int o, long now);
    abstract void write(int o, int v, long now);
    /** Kao read, ali bez posledica po stanje. */
    int peek(int o, long now) { return read(o, now); }
    /** Reset kroz RCC: registri dobijaju pocetne vrednosti. */
    void reset(long now) { }
    long next() { return Long.MAX_VALUE; }
    void advance(long now) { }
}
