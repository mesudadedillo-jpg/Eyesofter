package com.eyesofter.registro;

import java.time.LocalDate;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * CURP (Clave Única de Registro de Población): la identidad del alumno en las tres plataformas.
 * Mismas reglas que el portal (Validation/Curp.cs) y el servidor (repos/AltaAlumnos.kt).
 */
public final class Curp {
    private static final Pattern FORMATO = Pattern.compile(
            "^[A-Z][AEIOUX][A-Z]{2}\\d{2}(0[1-9]|1[0-2])(0[1-9]|[12]\\d|3[01])[HMX]"
                    + "(AS|BC|BS|CC|CL|CM|CS|CH|DF|DG|GT|GR|HG|JC|MC|MN|MS|NT|NL|OC|PL|QT|QR|SP|SL|SR|TC|TS|TL|VZ|YN|ZS|NE)"
                    + "[B-DF-HJ-NP-TV-Z]{3}[A-Z\\d]\\d$");

    public static final String MENSAJE_FORMATO = "La CURP debe tener 18 caracteres, por ejemplo GOLA150310MHGRPNA4.";

    private Curp() { }

    public static String normalizar(String curp) { return curp == null ? "" : curp.trim().toUpperCase(Locale.ROOT); }

    public static boolean esValida(String curp) { return FORMATO.matcher(normalizar(curp)).matches(); }

    /** Fecha que trae la CURP (el carácter 17 dice el siglo: dígito = 1900, letra = 2000), o null. */
    public static LocalDate fechaNacimiento(String curp) {
        String c = normalizar(curp);
        if (!esValida(c)) return null;
        int siglo = Character.isDigit(c.charAt(16)) ? 1900 : 2000;
        try {
            return LocalDate.of(siglo + Integer.parseInt(c.substring(4, 6)), Integer.parseInt(c.substring(6, 8)), Integer.parseInt(c.substring(8, 10)));
        } catch (Exception e) {
            return null;
        }
    }
}
