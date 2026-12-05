package com.eyesofter.ui;

import com.eyesofter.db.GestorBaseDatos;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** Registro del escritorio: CURP obligatoria y el tutor puede esperar (mismas reglas que el portal). */
class ValidacionRegistroTest {
    private static final String CURP = "RUPL170823MHGZRCA4";

    @Test
    void bastaCurpYNombreSinTutor() {
        assertNull(ControladorRegistro.validar(CURP, "Lucía Ruiz Pérez", null, "", "", false));
        assertNull(ControladorRegistro.validar(CURP, "Lucía Ruiz Pérez", LocalDate.of(2017, 8, 23), "", "", false));
    }

    @Test
    void laCurpEsObligatoriaYConFormato() {
        assertNotNull(ControladorRegistro.validar("", "Lucía", null, "", "", false));
        assertNotNull(ControladorRegistro.validar("FOLIO-9", "Lucía", null, "", "", false));
        // Registros anteriores de este equipo guardados con folio siguen sirviendo.
        assertNull(ControladorRegistro.validar("FOLIO-9", "Lucía", null, "", "", true));
    }

    @Test
    void laFechaDebeCoincidirConLaCurp() {
        String e = ControladorRegistro.validar(CURP, "Lucía Ruiz Pérez", LocalDate.of(2017, 8, 24), "", "", false);
        assertTrue(e != null && e.contains("23/08/2017"), e);
    }

    @Test
    void elTelefonoEsDelTutor() {
        assertNotNull(ControladorRegistro.validar(CURP, "Lucía", null, "Laura Ruiz", "123", false));
        assertNotNull(ControladorRegistro.validar(CURP, "Lucía", null, "", "7711234567", false));
        assertNull(ControladorRegistro.validar(CURP, "Lucía", null, "Laura Ruiz", "771 123 4567", false));
    }

    @Test
    void losHermanosCompartenTutorPorTelefono() {
        assertEquals("TEL-7711234567", GestorBaseDatos.llaveTutorLocal(CURP, "771-123-4567"));
        assertEquals("T-" + CURP, GestorBaseDatos.llaveTutorLocal(CURP, ""));
    }
}
