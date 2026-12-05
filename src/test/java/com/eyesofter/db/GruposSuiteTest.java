package com.eyesofter.db;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;

/** Reglas de la fase 3 (grupos en el portal). */
class GruposSuiteTest {

    @Test
    void soloPrimariaYSecundariaDeLaAALaF() {
        assertNull(GruposSuite.motivoSoloLocal("Primaria", "B"));
        assertNull(GruposSuite.motivoSoloLocal("secundaria", "f"));
        assertNotNull(GruposSuite.motivoSoloLocal("Preescolar", "A"));
        assertNotNull(GruposSuite.motivoSoloLocal("Primaria", "G"));
        assertEquals("Secundaria", GruposSuite.nivelPortal("SECUNDARIA"));
        assertEquals("Primaria", GruposSuite.nivelPortal("primaria"));
    }

    @Test
    void lasFechasIdaYVueltaConservanElMomento() {
        String local = "2026-08-20T10:30:00";
        OffsetDateTime portal = GruposSuite.aPortal(local);
        assertNotNull(portal);
        assertEquals(local, GruposSuite.aLocal(portal));
        assertNull(GruposSuite.aPortal(""));
        assertNull(GruposSuite.aLocal(null));
    }
}
