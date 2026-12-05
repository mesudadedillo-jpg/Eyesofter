package com.eyesofter.registro;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** Mismas reglas de CURP que el portal y el servidor. */
class CurpTest {
    @Test
    void revisaElFormato() {
        assertTrue(Curp.esValida("GOLA150310MHGMPNA2"));
        assertTrue(Curp.esValida(" gola150310mhgmpna2 "));
        assertFalse(Curp.esValida("GOLA151310MHGMPNA2"));   // mes 13
        assertFalse(Curp.esValida("GOLA150310MZZMPNA2"));   // entidad inexistente
        assertFalse(Curp.esValida("GOLA150310MHGMPNA"));    // 17 caracteres
        assertFalse(Curp.esValida(null));
    }

    @Test
    void laFechaSaleDeLaCurpConSuSiglo() {
        assertEquals(LocalDate.of(2015, 3, 10), Curp.fechaNacimiento("GOLA150310MHGMPNA2"));
        assertEquals(LocalDate.of(1985, 3, 10), Curp.fechaNacimiento("GOLA850310MHGMPN02"));
        assertNull(Curp.fechaNacimiento("FOLIO-123"));
    }
}
