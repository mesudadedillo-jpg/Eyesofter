package com.eyesofter.ui;

import com.eyesofter.db.GestorBaseDatos;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.Period;

import static org.junit.jupiter.api.Assertions.*;

/** Registro del escritorio: CURP y edad obligatorias, el tutor puede esperar (mismas reglas que el portal). */
class ValidacionRegistroTest {
    private static final String CURP = "RUPL170823MHGZRCA4";
    /** Edad que hoy le corresponde a la CURP de prueba (nació el 23/08/2017). */
    private static final String EDAD = String.valueOf(Period.between(LocalDate.of(2017, 8, 23), LocalDate.now()).getYears());

    @Test
    void bastaCurpEdadYNombreSinTutor() {
        assertNull(ControladorRegistro.validar(CURP, "Lucía Ruiz Pérez", null, EDAD, "", "", false));
        assertNull(ControladorRegistro.validar(CURP, "Lucía Ruiz Pérez", LocalDate.of(2017, 8, 23), EDAD, "", "", false));
    }

    @Test
    void laCurpEsObligatoriaYConFormato() {
        assertNotNull(ControladorRegistro.validar("", "Lucía", null, EDAD, "", "", false));
        assertNotNull(ControladorRegistro.validar("FOLIO-9", "Lucía", null, EDAD, "", "", false));
        // Registros anteriores de este equipo guardados con folio siguen sirviendo (con su edad).
        assertNull(ControladorRegistro.validar("FOLIO-9", "Lucía", null, "8", "", "", true));
    }

    @Test
    void laEdadEsObligatoriaYDebeCoincidirConLaCurp() {
        String sinEdad = ControladorRegistro.validar(CURP, "Lucía Ruiz Pérez", null, "", "", "", false);
        assertTrue(sinEdad != null && sinEdad.contains("edad"), sinEdad);
        assertNotNull(ControladorRegistro.validar(CURP, "Lucía Ruiz Pérez", null, "ocho", "", "", false));
        assertNotNull(ControladorRegistro.validar("FOLIO-9", "Lucía", null, "", "", "", true));
        String otra = ControladorRegistro.validar(CURP, "Lucía Ruiz Pérez", null, String.valueOf(Integer.parseInt(EDAD) + 1), "", "", false);
        assertTrue(otra != null && otra.contains("debe ser " + EDAD + " años"), otra);
    }

    @Test
    void laEdadSeCalculaEnAniosCumplidos() {
        LocalDate hoy = LocalDate.of(2026, 8, 22);
        assertNull(ControladorRegistro.validarEdad("8", LocalDate.of(2017, 8, 23), hoy));   // cumple 9 mañana
        assertNotNull(ControladorRegistro.validarEdad("9", LocalDate.of(2017, 8, 23), hoy));
        assertNotNull(ControladorRegistro.validarEdad("130", null, hoy));
    }

    @Test
    void laFechaDebeCoincidirConLaCurp() {
        String e = ControladorRegistro.validar(CURP, "Lucía Ruiz Pérez", LocalDate.of(2017, 8, 24), EDAD, "", "", false);
        assertTrue(e != null && e.contains("23/08/2017"), e);
    }

    @Test
    void elTelefonoEsDelTutor() {
        assertNotNull(ControladorRegistro.validar(CURP, "Lucía", null, EDAD, "Laura Ruiz", "123", false));
        assertNotNull(ControladorRegistro.validar(CURP, "Lucía", null, EDAD, "", "7711234567", false));
        assertNull(ControladorRegistro.validar(CURP, "Lucía", null, EDAD, "Laura Ruiz", "771 123 4567", false));
    }

    @Test
    void losHermanosCompartenTutorPorTelefono() {
        assertEquals("TEL-7711234567", GestorBaseDatos.llaveTutorLocal(CURP, "771-123-4567"));
        assertEquals("T-" + CURP, GestorBaseDatos.llaveTutorLocal(CURP, ""));
    }
}
