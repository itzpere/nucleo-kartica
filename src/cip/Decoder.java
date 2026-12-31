package cip;

/**
 * Prevodi Thumb-2 instrukciju u jedan int (operacija i registri) i jedan int konstante.
 * Raspored: 0-7 operacija, 8-11 rd, 12-15 rn, 16-19 rm, 20-23 ra, 24-30 misc, 31 = instrukcija ima 4 bajta.
 */
final class Decoder {
    // Ceste operacije, izvrsava ih glavna petlja (Cpu.inner).
    static final int COND = 2, NOP = 3, MOV_I = 4, MOVS_I = 5, MOV_R = 6, ADD_I = 7, ADDS_I = 8, SUBS_I = 9, CMP_I = 10,
        ADD_R = 11, ADDS_R = 12, SUBS_R = 13, CMP_R = 14, LSLS_I = 15, LSRS_I = 16, AND_I = 17, ORR_I = 18, ANDS_R = 19, ORRS_R = 20,
        B = 21, BCC = 22, BL = 23, BX = 24, CBZ = 25, CBNZ = 26, LDR_I = 27, STR_I = 28, LDRB_I = 29, STRB_I = 30, LDR_R = 31,
        LDR_LIT = 32, PUSH = 33, POP = 34, UXTB = 35, BLX = 36, LSL_I = 37;
    // Retke operacije (Cpu.rare).
    static final int RARE = 64, DP_I = 64, DP_R = 65, SHIFT_R = 66, LS_I = 67, LS_R = 68, DUAL = 69, LDM = 70, STM = 71, TB = 72,
        MUL = 73, MLA = 74, MLS = 75, LONGMUL = 76, SDIV = 77, UDIV = 78, UNARY = 79, EXTEND = 80, BFX = 81, BFI = 82, MOVT = 83,
        MRS = 84, MSR = 85, CPS = 86, SVC = 87, BKPT = 88, WFI = 89, LDREX = 90, STREX = 91, CLREX = 92, SAT = 93, PARALLEL = 94,
        SEL = 95, PKH = 96, MULHW = 97,
        FP = 100, FP3 = 100, FP2 = 101, FMOV_I = 102, FLDR = 103, FSTR = 104, FLDM = 105, FSTM = 106, FMOV_SR = 107, FMOV_RS = 108,
        FMOV_SS = 109, FMOV_RR = 110, VMSR = 111, VMRS = 112, STOP = 99, BREAK = 98, UNDEF = 127;
    // ALU kodovi iz ARM tabele; MOV i MVN koriste dva slobodna broja.
    static final int AND = 0, BIC = 1, ORR = 2, ORN = 3, EOR = 4, MOV = 5, MVN = 7, ADD = 8, ADC = 10, SBC = 11, SUB = 13, RSB = 14;
    static final int S = 16, NOWRITE = 32;

    int imm;        // konstanta poslednje dekodirane instrukcije
    private int carry;  // prenos iz ThumbExpandImm: 0 bez promene, 1 = 0, 2 = 1

    static boolean wide(int h1) { return h1 >>> 11 >= 29; }

    private static int op(int op, int rd, int rn, int rm, int ra, int misc) {
        return op | rd << 8 | rn << 12 | rm << 16 | ra << 20 | misc << 24;
    }

    /** it: instrukcija je u IT bloku, pa 16-bitne ne menjaju zastavice. */
    int decode(int pc, int h1, int h2, boolean it) {
        imm = 0;
        return wide(h1) ? wide(pc, h1, h2) | 1 << 31 : narrow(pc, h1, it);
    }

    private int narrow(int pc, int h, boolean it) {
        int rd = h & 7, rn = h >> 3 & 7, rm = h >> 6 & 7, r8 = h >> 8 & 7, i8 = h & 255, i5 = h >> 6 & 31, s = it ? 0 : S;
        switch (h >>> 11) {
            case 0: case 1: case 2: {
                int type = h >>> 11, n = i5 == 0 && type != 0 ? 32 : i5;
                if (!it && type == 0 && n != 0) { imm = n; return op(LSLS_I, rd, 0, rn, 0, 0); }
                if (!it && type == 1) { imm = n; return op(LSRS_I, rd, 0, rn, 0, 0); }
                imm = type << 8 | n; return op(DP_R, rd, 0, rn, 0, MOV | s);
            }
            case 3:
                if ((h & 0x400) != 0) return addImm(rd, rn, (h & 0x200) != 0, rm, it);
                if ((h & 0x200) != 0) return it ? op(DP_R, rd, rn, rm, 0, SUB) : op(SUBS_R, rd, rn, rm, 0, 0);
                return op(it ? ADD_R : ADDS_R, rd, rn, rm, 0, 0);
            case 4: imm = i8; return op(it ? MOV_I : MOVS_I, r8, 0, 0, 0, 0);
            case 5: imm = i8; return op(CMP_I, 0, r8, 0, 0, 0);
            case 6: return addImm(r8, r8, false, i8, it);
            case 7: return addImm(r8, r8, true, i8, it);
            case 8: return (h & 0x400) == 0 ? alu16(h, rd, rn, it, s) : special(h);
            case 9: imm = (pc + 4 & ~3) + i8 * 4; return op(LDR_LIT, r8, 0, 0, 0, 0);
            case 10: case 11: {
                int k = h >> 9 & 7;     // STR STRH STRB LDRSB LDR LDRH LDRB LDRSH
                if (k == 4) return op(LDR_R, rd, rn, rm, 0, 0);
                return op(LS_R, rd, rn, rm, 0, new int[]{ls(0, 2, 0), ls(0, 1, 0), ls(0, 0, 0), ls(1, 0, 1), 0, ls(1, 1, 0), ls(1, 0, 0), ls(1, 1, 1)}[k]);
            }
            case 12: imm = i5 * 4; return op(STR_I, rd, rn, 0, 0, 0);
            case 13: imm = i5 * 4; return op(LDR_I, rd, rn, 0, 0, 0);
            case 14: imm = i5; return op(STRB_I, rd, rn, 0, 0, 0);
            case 15: imm = i5; return op(LDRB_I, rd, rn, 0, 0, 0);
            case 16: imm = i5 * 2; return op(LS_I, rd, rn, 0, 0, ls(0, 1, 0));
            case 17: imm = i5 * 2; return op(LS_I, rd, rn, 0, 0, ls(1, 1, 0));
            case 18: imm = i8 * 4; return op(STR_I, r8, 13, 0, 0, 0);
            case 19: imm = i8 * 4; return op(LDR_I, r8, 13, 0, 0, 0);
            case 20: imm = (pc + 4 & ~3) + i8 * 4; return op(MOV_I, r8, 0, 0, 0, 0);
            case 21: imm = i8 * 4; return op(ADD_I, r8, 13, 0, 0, 0);
            case 22: case 23: return misc16(pc, h);
            case 24: imm = i8; return op(STM, 0, r8, 0, 0, 1);
            case 25: imm = i8; return op(LDM, 0, r8, 0, 0, (i8 >> r8 & 1) ^ 1);
            case 26: case 27: {
                int c = h >> 8 & 15;
                if (c == 15) { imm = i8; return op(SVC, 0, 0, 0, 0, 0); }
                if (c == 14) return UNDEF;
                imm = pc + 4 + ((byte) h << 1); return op(BCC, 0, 0, 0, 0, c);
            }
            default: imm = pc + 4 + (h << 21 >> 20); return B;
        }
    }

    private int addImm(int rd, int rn, boolean sub, int v, boolean it) {
        imm = it && sub ? -v : v;
        return op(it ? ADD_I : sub ? SUBS_I : ADDS_I, rd, rn, 0, 0, 0);
    }

    private int alu16(int h, int rd, int rm, boolean it, int s) {
        switch (h >> 6 & 15) {
            case 0: return it ? op(DP_R, rd, rd, rm, 0, AND) : op(ANDS_R, rd, rd, rm, 0, 0);
            case 1: return op(DP_R, rd, rd, rm, 0, EOR | s);
            case 2: return op(SHIFT_R, rd, rd, rm, 0, s);
            case 3: return op(SHIFT_R, rd, rd, rm, 1, s);
            case 4: return op(SHIFT_R, rd, rd, rm, 2, s);
            case 5: return op(DP_R, rd, rd, rm, 0, ADC | s);
            case 6: return op(DP_R, rd, rd, rm, 0, SBC | s);
            case 7: return op(SHIFT_R, rd, rd, rm, 3, s);
            case 8: return op(DP_R, 0, rd, rm, 0, AND | S | NOWRITE);
            case 9: return op(DP_I, rd, rm, 0, 0, RSB | s);
            case 10: return op(CMP_R, 0, rd, rm, 0, 0);
            case 11: return op(DP_R, 0, rd, rm, 0, ADD | S | NOWRITE);
            case 12: return it ? op(DP_R, rd, rd, rm, 0, ORR) : op(ORRS_R, rd, rd, rm, 0, 0);
            case 13: return op(MUL, rd, rd, rm, 0, s);
            case 14: return op(DP_R, rd, rd, rm, 0, BIC | s);
            default: return op(DP_R, rd, 0, rm, 0, MVN | s);
        }
    }

    private int special(int h) {
        int rdn = h & 7 | h >> 4 & 8, rm = h >> 3 & 15;
        switch (h >> 8 & 3) {
            case 0: return rdn == 15 || rm == 15 ? op(DP_R, rdn, rdn, rm, 0, ADD) : op(ADD_R, rdn, rdn, rm, 0, 0);
            case 1: return op(CMP_R, 0, rdn, rm, 0, 0);
            case 2: return rdn == 15 || rm == 15 ? op(DP_R, rdn, 0, rm, 0, MOV) : op(MOV_R, rdn, 0, rm, 0, 0);
            default: return op((h & 0x80) != 0 ? BLX : BX, 0, 0, rm, 0, 0);
        }
    }

    private int misc16(int pc, int h) {
        int rd = h & 7, rm = h >> 3 & 7;
        if ((h & 0xF500) == 0xB100) {
            imm = pc + 4 + (h >> 2 & 0x3E | h >> 3 & 0x40);
            return op((h & 0x800) != 0 ? CBNZ : CBZ, 0, rd, 0, 0, 0);
        }
        switch (h >> 8 & 15) {
            case 0: imm = (h & 0x80) != 0 ? -(h & 0x7F) * 4 : (h & 0x7F) * 4; return op(ADD_I, 13, 13, 0, 0, 0);
            case 2: {
                int k = h >> 6 & 3;     // SXTH SXTB UXTH UXTB
                return k == 3 ? op(UXTB, rd, 0, rm, 0, 0) : op(EXTEND, rd, 15, rm, 0, new int[]{0, 4, 1, 5}[k]);
            }
            case 4: case 5: imm = h & 0xFF | (h & 0x100) << 6; return PUSH;
            case 6: if ((h & 0xE0) == 0x60) { imm = h & 3; return op(CPS, 0, 0, 0, 0, h >> 4 & 1); } return UNDEF;
            case 10: { int k = h >> 6 & 3; return k == 2 ? UNDEF : op(UNARY, rd, 0, rm, 0, k); }
            case 12: case 13: imm = h & 0xFF | (h & 0x100) << 7; return POP;
            case 14: imm = h & 255; return BKPT;
            case 15: return (h & 0xFF) == 0x30 || (h & 0xFF) == 0x20 ? WFI : NOP;   // IT obradjuje Cpu
            default: return UNDEF;
        }
    }

    /** misc za LS_I i LS_R: bit 0 citanje, 1-2 velicina, 3 sa znakom. */
    private static int ls(int load, int size, int signed) { return load | size << 1 | signed << 3; }

    private int expand(int h1, int h2) {
        int i12 = (h1 & 0x400) << 1 | h2 >> 4 & 0x700 | h2 & 255, v = i12 & 255;
        carry = 0;
        if (i12 >> 10 == 0) {
            switch (i12 >> 8) { case 0: return v; case 1: return v | v << 16; case 2: return v << 8 | v << 24; default: return v * 0x01010101; }
        }
        v = Integer.rotateRight(0x80 | i12 & 127, i12 >> 7);
        carry = v < 0 ? 2 : 1;
        return v;
    }

    private int wide(int pc, int h1, int h2) {
        int o1 = h1 >> 11 & 3, o2 = h1 >> 4 & 0x7F, rn = h1 & 15, rd = h2 >> 8 & 15, rt = h2 >> 12, rm = h2 & 15;
        if (o1 == 1) {
            if ((o2 & 0x40) != 0) return fpu(pc, h1, h2);
            if ((o2 & 0x20) != 0) return dp(o2 >> 1 & 15, (h1 & 16) != 0, rd, rn, rm, h2 >> 4 & 3, h2 >> 10 & 0x1C | h2 >> 6 & 3);
            if ((o2 & 4) == 0) {
                int dir = h1 >> 7 & 3;
                if (dir == 0 || dir == 3) return UNDEF;
                imm = h2;
                if ((h1 & 16) != 0) return rn == 13 && dir == 1 && (h1 & 32) != 0 ? POP : op(LDM, 0, rn, 0, 0, h1 >> 5 & 1 | dir & 2);
                return rn == 13 && dir == 2 && (h1 & 32) != 0 ? PUSH : op(STM, 0, rn, 0, 0, h1 >> 5 & 1 | dir & 2);
            }
            return dual(pc, h1, h2, rn, rt, rd, rm);
        }
        if (o1 == 2) {
            if ((h2 & 0x8000) != 0) return branch(pc, h1, h2);
            return (o2 & 0x20) == 0 ? dpImm(h1, h2, rn, rd) : plainImm(pc, h1, h2, rn, rd);
        }
        if ((o2 & 0x40) != 0) return UNDEF;
        if ((o2 & 0x60) == 0) return single(pc, h1, h2, rn, rt, rm);
        if ((o2 & 0x70) == 0x20) return dpReg(h1, h2, rn, rd, rm);
        if ((o2 & 0x78) == 0x30) return mul(h1, h2, rn, rd, rm, rt);
        return longMul(h1, h2, rn, rd, rm, rt);
    }

    private int dp(int alu, boolean s, int rd, int rn, int rm, int type, int n) {
        if (alu == 6) { imm = n; return op(PKH, rd, rn, rm, 0, type >> 1); }
        if (type == 1 || type == 2) { if (n == 0) n = 32; } else if (type == 3 && n == 0) type = 4;     // 4 = RRX
        imm = type << 8 | n;
        int m = kind(alu, s, rd, rn);
        if (m < 0) return UNDEF;
        boolean plain = type == 0 && n == 0 && rd < 15 && rn < 15 && rm < 15;
        if (plain && m == ADD) return op(ADD_R, rd, rn, rm, 0, 0);
        if (plain && m == (ADD | S)) return op(ADDS_R, rd, rn, rm, 0, 0);
        if (plain && m == (SUB | S)) return op(SUBS_R, rd, rn, rm, 0, 0);
        if (m == MOV && rd < 15 && rm < 15 && type == 0) { imm = n; return op(n == 0 ? MOV_R : LSL_I, rd, 0, rm, 0, 0); }
        return op(DP_R, rd, rn, rm, 0, m);
    }

    private static int kind(int alu, boolean s, int rd, int rn) {
        int m = alu;
        if (rn == 15 && alu == ORR) m = MOV; else if (rn == 15 && alu == ORN) m = MVN;
        else if (rd == 15 && s && (alu == AND || alu == EOR || alu == ADD || alu == SUB)) return alu | S | NOWRITE;
        if (alu == 5 || alu == 6 || alu == 7 || alu == 9 || alu == 12 || alu == 15) return -1;
        return s ? m | S : m;
    }

    private int dpImm(int h1, int h2, int rn, int rd) {
        int v = expand(h1, h2), m = kind(h1 >> 5 & 15, (h1 & 16) != 0, rd, rn);
        if (m < 0) return UNDEF;
        imm = v;
        switch (m) {
            case MOV: return op(MOV_I, rd, 0, 0, 0, 0);
            case MVN: imm = ~v; return op(MOV_I, rd, 0, 0, 0, 0);
            case AND: return op(AND_I, rd, rn, 0, 0, 0);
            case BIC: imm = ~v; return op(AND_I, rd, rn, 0, 0, 0);
            case ORR: return op(ORR_I, rd, rn, 0, 0, 0);
            case ADD: return op(ADD_I, rd, rn, 0, 0, 0);
            case SUB: imm = -v; return op(ADD_I, rd, rn, 0, 0, 0);
            case ADD | S: return op(ADDS_I, rd, rn, 0, 0, 0);
            case SUB | S: return op(SUBS_I, rd, rn, 0, 0, 0);
            case SUB | S | NOWRITE: return op(CMP_I, 0, rn, 0, 0, 0);
            default: return op(DP_I, rd, rn, 0, carry, m);
        }
    }

    private int plainImm(int pc, int h1, int h2, int rn, int rd) {
        int i12 = (h1 & 0x400) << 1 | h2 >> 4 & 0x700 | h2 & 255, i5 = h2 >> 10 & 0x1C | h2 >> 6 & 3, w = h2 & 31;
        switch (h1 >> 4 & 31) {
            case 0: if (rn == 15) { imm = (pc + 4 & ~3) + i12; return op(MOV_I, rd, 0, 0, 0, 0); } imm = i12; return op(ADD_I, rd, rn, 0, 0, 0);
            case 10: if (rn == 15) { imm = (pc + 4 & ~3) - i12; return op(MOV_I, rd, 0, 0, 0, 0); } imm = -i12; return op(ADD_I, rd, rn, 0, 0, 0);
            case 4: imm = rn << 12 | i12; return op(MOV_I, rd, 0, 0, 0, 0);
            case 12: imm = rn << 12 | i12; return op(MOVT, rd, 0, 0, 0, 0);
            case 16: case 18: case 24: case 26: imm = i5 << 8 | w; return op(SAT, rd, rn, 0, h1 >> 5 & 1, h1 >> 7 & 1);
            case 20: imm = i5 << 8 | w + 1; return op(BFX, rd, rn, 0, 0, 1);
            case 28: imm = i5 << 8 | w + 1; return op(BFX, rd, rn, 0, 0, 0);
            case 22: if (w < i5) return UNDEF; imm = i5 << 8 | w - i5 + 1; return op(BFI, rd, rn, 0, 0, 0);
            default: return UNDEF;
        }
    }

    private int branch(int pc, int h1, int h2) {
        int s = h1 << 21 >> 31, j1 = h2 >> 13 & 1, j2 = h2 >> 11 & 1;
        if ((h2 & 0x5000) == 0) {
            int c = h1 >> 6 & 15;
            if (c < 14) { imm = pc + 4 + (s << 20 | j2 << 19 | j1 << 18 | (h1 & 63) << 12 | (h2 & 0x7FF) << 1); return op(BCC, 0, 0, 0, 0, c); }
            int k = h1 >> 4 & 127;
            if (k == 0x38 || k == 0x39) { imm = h2 & 255; return op(MSR, 0, h1 & 15, 0, 0, h2 >> 10 & 3); }
            if (k == 0x3E || k == 0x3F) { imm = h2 & 255; return op(MRS, h2 >> 8 & 15, 0, 0, 0, 0); }
            if (k == 0x3A) return (h2 & 0xFF) == 2 || (h2 & 0xFF) == 3 ? WFI : NOP;
            if (k == 0x3B) return (h2 >> 4 & 15) == 2 ? CLREX : NOP;     // DSB, DMB i ISB ovde nemaju posla
            return UNDEF;
        }
        if ((h2 & 0x5000) == 0x4000) return UNDEF;
        imm = pc + 4 + (s << 24 | (j1 ^ s & 1 ^ 1) << 23 | (j2 ^ s & 1 ^ 1) << 22 | (h1 & 0x3FF) << 12 | (h2 & 0x7FF) << 1);
        return (h2 & 0x4000) != 0 ? BL : B;
    }

    private int dual(int pc, int h1, int h2, int rn, int rt, int rt2, int rm) {
        int pw = h1 >> 7 & 2 | h1 >> 5 & 1, load = h1 >> 4 & 1, i = (h2 & 255) * 4;     // pw: P=2, W=1
        if (pw != 0) {
            imm = (h1 & 0x80) != 0 ? i : -i;
            if (rn == 15) imm += pc + 4 & ~3;
            return op(DUAL, rt, rn, 0, rt2, load | pw << 1);
        }
        if ((h1 & 0x80) == 0) { imm = i; return load != 0 ? op(LDREX, rt, rn, 0, 0, 2) : op(STREX, rt, rn, 0, rt2, 2); }
        int k = h2 >> 4 & 15;
        if (load != 0 && k < 2) return op(TB, 0, rn, rm, 0, k);
        if (k == 4 || k == 5) return load != 0 ? op(LDREX, rt, rn, 0, 0, k - 4) : op(STREX, rt, rn, 0, rm, k - 4);
        return UNDEF;
    }

    private int single(int pc, int h1, int h2, int rn, int rt, int rm) {
        int load = h1 >> 4 & 1, size = h1 >> 5 & 3, signed = h1 >> 8 & 1, m = ls(load, size, signed);
        if (size == 3 || size == 2 && signed != 0) return UNDEF;
        if (rt == 15 && load != 0 && size < 2) return NOP;      // PLD, PLI
        if (rn == 15) {
            int i = h2 & 0xFFF;
            imm = (pc + 4 & ~3) + ((h1 & 0x80) != 0 ? i : -i);
            return load == 0 ? UNDEF : size == 2 && rt < 15 ? op(LDR_LIT, rt, 0, 0, 0, 0) : op(LS_I, rt, 15, 0, 0, m);
        }
        if ((h1 & 0x80) != 0) {
            imm = h2 & 0xFFF;
            if (rt < 15 && signed == 0) {
                if (size == 2) return op(load != 0 ? LDR_I : STR_I, rt, rn, 0, 0, 0);
                if (size == 0) return op(load != 0 ? LDRB_I : STRB_I, rt, rn, 0, 0, 0);
            }
            return op(LS_I, rt, rn, 0, 0, m);
        }
        if ((h2 & 0x800) != 0) {
            int p = h2 >> 10 & 1, w = h2 >> 8 & 1;
            if (p == 0 && w == 0) return UNDEF;
            imm = (h2 & 0x200) != 0 ? h2 & 255 : -(h2 & 255);
            boolean unpriv = (h2 & 0x700) == 0x600;
            return op(LS_I, rt, rn, 0, unpriv || w == 0 ? 0 : p == 0 ? 2 : 1, m);   // ra: 0 bez upisa, 1 pre, 2 posle
        }
        if ((h2 & 0x7C0) != 0) return UNDEF;
        imm = h2 >> 4 & 3;
        return op(LS_R, rt, rn, rm, 0, m);
    }

    private int dpReg(int h1, int h2, int rn, int rd, int rm) {
        int k = h1 >> 4 & 15, k2 = h2 >> 4 & 15;
        if (h2 >> 12 != 15) return UNDEF;
        if (k2 == 0 && k < 8) return op(SHIFT_R, rd, rn, rm, k >> 1, (k & 1) != 0 ? S : 0);
        if (k < 6 && k2 >= 8) { imm = (k2 & 3) * 8; return op(EXTEND, rd, rn, rm, 0, new int[]{0, 1, 2, 3, 4, 5}[k]); }
        if (k >= 8 && k2 < 8 && (k2 & 3) != 3) return op(PARALLEL, rd, rn, rm, k2, k & 7);
        if (k == 9 && k2 >= 8 && k2 < 12) return op(UNARY, rd, 0, rm, 0, new int[]{0, 1, 5, 3}[k2 - 8]);
        if (k == 10 && k2 == 8) return op(SEL, rd, rn, rm, 0, 0);
        if (k == 11 && k2 == 8) return op(UNARY, rd, 0, rm, 0, 4);
        return UNDEF;
    }

    private int mul(int h1, int h2, int rn, int rd, int rm, int ra) {
        int k = h1 >> 4 & 7, k2 = h2 >> 4 & 15;
        if (k == 0 && k2 == 0) return ra == 15 ? op(MUL, rd, rn, rm, 0, 0) : op(MLA, rd, rn, rm, ra, 0);
        if (k == 0 && k2 == 1) return op(MLS, rd, rn, rm, ra, 0);
        if (k == 1 && k2 < 4) return op(MULHW, rd, rn, rm, ra, k2);
        return UNDEF;
    }

    private int longMul(int h1, int h2, int rn, int hi, int rm, int lo) {
        int k = h1 >> 4 & 7, k2 = h2 >> 4 & 15;
        if (k == 1 && k2 == 15) return op(SDIV, hi, rn, rm, 0, 0);
        if (k == 3 && k2 == 15) return op(UDIV, hi, rn, rm, 0, 0);
        if (k2 == 0 && (k == 0 || k == 2 || k == 4 || k == 6)) return op(LONGMUL, lo, rn, rm, hi, k >> 1);
        if (k == 6 && k2 == 6) return op(LONGMUL, lo, rn, rm, hi, 4);
        return UNDEF;
    }

    /** FPU. Registri S su 5-bitni, pa idu u imm (d | n << 8 | m << 16) ili u misc. D registar je par S registara. */
    private int fpu(int pc, int h1, int h2) {
        int cp = h2 >> 8 & 15, vd = h2 >> 12, vn = h1 & 15, vm = h2 & 15, dbit = h1 >> 6 & 1, load = h1 >> 4 & 1, rt = vd;
        if (cp != 10 && cp != 11) return UNDEF;
        boolean dbl = cp == 11;
        int sd = dbl ? (dbit << 4 | vd) << 1 : vd << 1 | dbit, sn = vn << 1 | h2 >> 7 & 1, sm = vm << 1 | h2 >> 5 & 1;
        if ((h1 & 0x200) == 0) {
            if ((h1 & 0x1E0) == 0x40) {
                int m = dbl ? ((h2 >> 5 & 1) << 4 | vm) << 1 : sm;
                return m > 30 || (h2 & 0xD0) != 0x10 ? UNDEF : op(load != 0 ? FMOV_RR : FMOV_SS, rt, vn, 0, 0, m);
            }
            int p = h1 >> 8 & 1, u = h1 >> 7 & 1, w = h1 >> 5 & 1, n = h2 & 255;
            if (p != 0 && w == 0) {
                imm = u != 0 ? n * 4 : -n * 4;
                if (vn == 15) imm += pc + 4 & ~3;
                return sd > (dbl ? 30 : 31) ? UNDEF : op(load != 0 ? FLDR : FSTR, 0, vn, 0, dbl ? 1 : 0, sd);
            }
            if (p == u || dbl && (n & 1) != 0) return UNDEF;
            if (n == 0 || sd + n > 32) return UNDEF;
            imm = n;
            return op(load != 0 ? FLDM : FSTM, 0, vn, 0, w | p << 1, sd);
        }
        if ((h2 & 16) != 0) {
            int k = h1 >> 5 & 7;
            if (dbl) { int x = ((h2 >> 7 & 1) << 4 | vn) << 1 | k; return k > 1 || x > 31 || (h2 & 0x60) != 0 ? UNDEF : op(load != 0 ? FMOV_RS : FMOV_SR, rt, 0, 0, 0, x); }
            if (k == 0) return op(load != 0 ? FMOV_RS : FMOV_SR, rt, 0, 0, 0, sn);
            return k == 7 && vn == 1 ? op(load != 0 ? VMRS : VMSR, rt, 0, 0, 0, 0) : UNDEF;
        }
        if (dbl) return UNDEF;      // racunanje sa double ovaj cip nema, radi ga biblioteka
        int k = h1 >> 5 & 4 | h1 >> 4 & 3, o = h2 >> 6 & 1, top = h2 >> 7 & 1;
        if (k < 7) { imm = sd | sn << 8 | sm << 16; return k == 4 && o != 0 ? UNDEF : op(FP3, k << 1 | o, 0, 0, 0, 0); }
        if (o == 0) { imm = (vn & 8) << 28 | ((vn & 4) != 0 ? 0x3E000000 : 0x40000000) | ((vn & 3) << 4 | vm) << 19; return op(FMOV_I, 0, 0, 0, 0, sd); }
        imm = sd | sm << 16;
        switch (vn) {
            case 0: return op(FP2, 0, 0, 0, 0, top == 0 ? Fpu.MOV : Fpu.ABS);
            case 1: return op(FP2, 0, 0, 0, 0, top == 0 ? Fpu.NEG : Fpu.SQRT);
            case 2: return op(FP2, 0, 0, 0, 0, Fpu.HALF + top);
            case 3: return op(FP2, 0, 0, 0, 0, Fpu.HALF + 2 + top);
            case 4: return op(FP2, 0, 0, 0, 0, Fpu.CMP);
            case 5: return op(FP2, 0, 0, 0, 0, Fpu.CMP0);
            case 8: return op(FP2, 0, 0, 0, 0, Fpu.FROM_U + top);
            case 12: case 13: return op(FP2, 0, 0, 0, 0, Fpu.TO_U + (vn & 1) + 2 * top);
            case 10: case 11: case 14: case 15: {
                int f = (top != 0 ? 32 : 16) - (vm << 1 | h2 >> 5 & 1);
                if (f < 0) return UNDEF;
                imm = sd | sd << 16 | f << 24;
                return op(FP2, 0, 0, 0, 0, Fpu.FIXED + (vn & 1) + (vn >> 1 & 2) + 4 * top);
            }
            default: return UNDEF;
        }
    }
}
