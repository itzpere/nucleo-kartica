package cip;

/** Sve sto nije flash ni RAM: periferije. Vreme je broj taktova procesora od ukljucenja. */
public interface Bus {
    int read(int address, int size, long now);
    void write(int address, int size, int value, long now);
    /** Takt u kome periferija sledeci put nesto menja sama od sebe. */
    long nextEvent();
    void advance(long now);
}
