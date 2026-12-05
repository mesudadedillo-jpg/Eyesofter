package com.eyesofter.db;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** Traducciones escritorio → portal (fase 2 de la conexión directa). Datos ficticios. */
class AlumnosSuiteTest {

    @Test
    void interpretaLosFormatosDeGrado() {
        assertEquals(new AlumnosSuite.Grado("Primaria", 3, "B"), AlumnosSuite.interpretarGrado("3° B - Primaria"));
        assertEquals(new AlumnosSuite.Grado("Secundaria", 2, "A"), AlumnosSuite.interpretarGrado("2° A - Secundaria"));
        assertEquals(new AlumnosSuite.Grado("Primaria", 4, "C"), AlumnosSuite.interpretarGrado("4 · C"));
        assertEquals(new AlumnosSuite.Grado("Secundaria", 1, "F"), AlumnosSuite.interpretarGrado("1F secundaria"));
        assertNull(AlumnosSuite.interpretarGrado("5° A - Secundaria"), "En secundaria no hay 5°");
        assertNull(AlumnosSuite.interpretarGrado("3° G"), "El grupo va de A a F");
        assertNull(AlumnosSuite.interpretarGrado(""));
    }

    @Test
    void separaNombreYApellidos() {
        assertArrayEquals(new String[]{"María José", "Pérez López"}, AlumnosSuite.separarNombre("María José Pérez López"));
        assertArrayEquals(new String[]{"Diego", "Ramírez Soto"}, AlumnosSuite.separarNombre("Diego Ramírez Soto"));
        assertArrayEquals(new String[]{"Ana", "Gómez"}, AlumnosSuite.separarNombre("Ana  Gómez"));
        assertNull(AlumnosSuite.separarNombre("Ana"));
    }

    @Test
    void tomaLaFechaDeLaCurpSiNoSeCapturo() {
        // CURP ficticia con fecha 15/03/2016 (carácter 17 letra = nacido desde el 2000).
        assertEquals(LocalDate.of(2016, 3, 15), AlumnosSuite.fechaNacimiento("", "PELA160315MHGRPNA1"));
        assertEquals(LocalDate.of(1990, 1, 2), AlumnosSuite.fechaNacimiento(null, "PELA900102HHGRPN01"));
        assertEquals(LocalDate.of(2015, 6, 1), AlumnosSuite.fechaNacimiento("2015-06-01", "PELA160315MHGRPNA1"));
        assertNull(AlumnosSuite.fechaNacimiento("", "NOESCURP"));
    }
}
