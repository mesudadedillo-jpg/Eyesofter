package com.eyesofter.seguridad;

import com.eyesofter.db.BaseDatosSuite;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprueba que el cifrado del escritorio sea COMPATIBLE con el del portal web.
 * La llave es la de desarrollo del portal (CifradoDatos.ClaveDesarrollo en C#), nunca la de producción.
 */
class CifradoDatosTest {

    /** Llave pública de desarrollo del portal ("desarrollo-solo-no-usar-en-prod-"). */
    private static final String LLAVE_DESARROLLO = "ZGVzYXJyb2xsby1zb2xvLW5vLXVzYXItZW4tcHJvZC0=";

    /** Este valor lo cifró el código C# del portal (EyesofterWeb/Seguridad/CifradoDatos.cs). */
    private static final String CIFRADO_POR_LA_WEB = "v1:vBu0oyM+ZHzI5lU7v4wd443mhwdJKq2Cg/repBtKQSl4Pu3t";

    @Test
    void descifraLoQueCifroLaWeb() {
        assertEquals("20/40 ñ", new CifradoDatos(LLAVE_DESARROLLO).descifrar(CIFRADO_POR_LA_WEB));
    }

    @Test
    void cifraYDescifraConElMismoFormato() {
        CifradoDatos c = new CifradoDatos(LLAVE_DESARROLLO);
        String a = c.cifrar("20/20");
        String b = c.cifrar("20/20");
        assertTrue(a.startsWith("v1:"));
        assertNotEquals(a, b, "Cada cifrado usa un nonce nuevo");
        assertEquals("20/20", c.descifrar(a));
        assertNull(c.cifrar(null));
        assertEquals("dato viejo sin cifrar", c.descifrar("dato viejo sin cifrar"));
    }

    @Test
    void llaveIncorrectaNoDescifra() {
        CifradoDatos otra = new CifradoDatos("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        assertThrows(IllegalStateException.class, () -> otra.descifrar(CIFRADO_POR_LA_WEB));
        assertThrows(IllegalArgumentException.class, () -> new CifradoDatos("corta"));
    }

    @Test
    void interpretaLaDireccionDeRailway() {
        var d = BaseDatosSuite.interpretar("postgresql://postgres:cl%40ve@ejemplo.proxy.rlwy.net:30576/railway");
        assertEquals("postgres", d.usuario());
        assertEquals("cl@ve", d.clave());
        assertEquals("jdbc:postgresql://ejemplo.proxy.rlwy.net:30576/railway?sslmode=require&connectTimeout=10&socketTimeout=30&ApplicationName=EYESOFTER-escritorio", d.jdbcUrl());
        assertFalse(d.jdbcUrl().contains("cl@ve") || d.jdbcUrl().contains("cl%40ve"), "La contraseña nunca va en la dirección JDBC");
        assertThrows(IllegalArgumentException.class, () -> BaseDatosSuite.interpretar("https://algo"));
        assertThrows(IllegalArgumentException.class, () -> BaseDatosSuite.interpretar("postgresql://ejemplo:5432/railway"));
    }
}
