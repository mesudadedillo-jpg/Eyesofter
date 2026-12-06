package com.eyesofter.sincronizacion;

import com.eyesofter.db.GestorBaseDatos;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Lo que el escritorio manda al portal para registrar al alumno (POST /api/escritorio/alumnos). */
class AltaAlumnoPortalTest {

    private static GestorBaseDatos.PacienteInfo lucia() {
        GestorBaseDatos.PacienteInfo p = new GestorBaseDatos.PacienteInfo();
        p.curp = "RUPL170823MHGZRCA4"; p.nombre = "Lucía Ruiz Pérez"; p.fechaNacimiento = "2017-08-23"; p.gradoGrupo = "3° B - Primaria";
        return p;
    }

    @Test
    void separaNombreYApellidos() {
        assertArrayEquals(new String[]{"Lucía", "Ruiz Pérez"}, AltaAlumnoPortal.separarNombre("Lucía Ruiz Pérez"));
        assertArrayEquals(new String[]{"María José", "Ruiz Pérez"}, AltaAlumnoPortal.separarNombre("  María José  Ruiz Pérez "));
        assertArrayEquals(new String[]{"Ana", "López"}, AltaAlumnoPortal.separarNombre("Ana López"));
    }

    @Test
    void entiendeGradoYGrupo() {
        assertArrayEquals(new String[]{"Primaria", "3", "B"}, AltaAlumnoPortal.nivelGradoGrupo("3° B - Primaria"));
        assertArrayEquals(new String[]{"Secundaria", "2", "C"}, AltaAlumnoPortal.nivelGradoGrupo("2c secundaria"));
        assertArrayEquals(new String[]{"Primaria", "5", "A"}, AltaAlumnoPortal.nivelGradoGrupo("5 A"));
        assertNull(AltaAlumnoPortal.nivelGradoGrupo("tercero"));
    }

    @Test
    void sinTutorSeMandaSinTutor() {
        String[] problema = new String[1];
        JsonObject o = AltaAlumnoPortal.cuerpo(lucia(), "", problema);
        assertNotNull(o, problema[0]);
        assertEquals("RUPL170823MHGZRCA4", o.get("curp").getAsString());
        assertEquals("Lucía", o.get("nombre").getAsString());
        assertEquals("Ruiz Pérez", o.get("apellidos").getAsString());
        assertEquals(3, o.get("grado").getAsInt());
        assertEquals("B", o.get("grupo").getAsString());
        // La edad viaja junto con la CURP y sale de su fecha de nacimiento.
        assertEquals(java.time.Period.between(java.time.LocalDate.of(2017, 8, 23),
                java.time.LocalDate.now(java.time.ZoneId.of("America/Mexico_City"))).getYears(), o.get("edad").getAsInt());
        assertFalse(o.has("tutor"));
        assertFalse(o.has("matricula"));
    }

    @Test
    void conTutorCompletoSeMandaSuTelefono() {
        GestorBaseDatos.PacienteInfo p = lucia();
        p.nombreTutor = "Laura Ruiz Pérez"; p.telefonoTutor = "771 123 4567"; p.correoTutor = "";
        JsonObject t = AltaAlumnoPortal.cuerpo(p, "PRI2026001", new String[1]).getAsJsonObject("tutor");
        assertEquals("7711234567", t.get("telefono").getAsString());
        assertEquals("Laura", t.get("nombre").getAsString());
        assertFalse(t.has("correo"));
        // Sin teléfono de 10 dígitos no se manda (el portal lo exige): se asigna después.
        p.telefonoTutor = "";
        assertFalse(AltaAlumnoPortal.cuerpo(p, "", new String[1]).has("tutor"));
    }

    @Test
    void sinCurpOSinGrupoNoSePuedeRegistrar() {
        String[] problema = new String[1];
        GestorBaseDatos.PacienteInfo p = lucia();
        p.curp = "FOLIO-1";
        assertNull(AltaAlumnoPortal.cuerpo(p, "", problema));
        assertTrue(problema[0].contains("CURP"));
        p = lucia();
        p.gradoGrupo = "";
        assertNull(AltaAlumnoPortal.cuerpo(p, "", problema));
        assertTrue(problema[0].contains("grado"));
    }
}
