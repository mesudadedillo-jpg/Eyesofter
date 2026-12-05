package com.eyesofter.db;

import com.eyesofter.config.AppConfig;
import com.eyesofter.seguridad.CifradoDatos;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Conexión DIRECTA a la base PostgreSQL de EYESOFTER Suite (la de Railway, la misma que
 * usan el portal web y la app móvil).
 *
 * <p>¿Por qué existe esta clase? Antes el escritorio solo guardaba en su archivo SQLite y
 * mandaba los tamizajes al servidor por internet. Ahora escribe directamente en las tablas
 * del portal ({@code alumnos}, {@code tutores}, {@code tamizajes}…), así lo que se captura
 * aquí aparece de inmediato en la web y en el móvil.</p>
 *
 * <p>Las tablas del portal están en <b>snake_case</b> (por ejemplo {@code fecha_nacimiento}),
 * porque así las crea Entity Framework en la web ({@code UseSnakeCaseNamingConvention}).</p>
 *
 * <p>Seguridad: la dirección incluye la contraseña de la base. Se captura en Configuración y se
 * guarda en {@code eyesofter_config.properties} de este equipo; nunca se escribe en el código
 * ni se muestra en pantalla después de guardarla.</p>
 */
public final class BaseDatosSuite {

    private BaseDatosSuite() { }

    /** Datos separados de la dirección {@code postgresql://usuario:clave@host:puerto/base}. */
    public record Destino(String jdbcUrl, String usuario, String clave, String host, int puerto, String base) { }

    /** Un plantel (escuela) de la tabla {@code planteles}. */
    public record Plantel(int id, String nombre) {
        @Override public String toString() { return nombre + " (#" + id + ")"; }
    }

    /** Resultado de "Probar conexión": si funcionó, qué encontró y qué falta. */
    public record Diagnostico(boolean conecto, String mensaje, List<Plantel> planteles) { }

    /** ¿Ya se capturó la dirección de la base? (no comprueba que funcione). */
    public static boolean estaConfigurada() {
        return AppConfig.URL_POSTGRES_SUITE != null && !AppConfig.URL_POSTGRES_SUITE.isBlank();
    }

    /**
     * Convierte la dirección que da Railway en una dirección JDBC.
     * Ejemplo: {@code postgresql://postgres:abc@reseau.proxy.rlwy.net:30576/railway}
     * → {@code jdbc:postgresql://reseau.proxy.rlwy.net:30576/railway?sslmode=require}
     * El usuario y la contraseña NO van en la dirección JDBC: van aparte (en Properties),
     * para que nunca aparezcan en un mensaje de error.
     */
    public static Destino interpretar(String direccion) {
        if (direccion == null || direccion.isBlank())
            throw new IllegalArgumentException("Falta la dirección de la base de datos.");
        String texto = direccion.trim();
        if (texto.startsWith("jdbc:")) texto = texto.substring(5);
        URI uri;
        try {
            uri = URI.create(texto);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("La dirección no tiene un formato válido. Debe verse así: postgresql://usuario:contraseña@host:puerto/base");
        }
        String esquema = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!esquema.equals("postgresql") && !esquema.equals("postgres"))
            throw new IllegalArgumentException("La dirección debe empezar con postgresql://");
        if (uri.getHost() == null || uri.getHost().isBlank())
            throw new IllegalArgumentException("A la dirección le falta el servidor (host).");
        if (uri.getRawUserInfo() == null || !uri.getRawUserInfo().contains(":"))
            throw new IllegalArgumentException("A la dirección le falta el usuario o la contraseña.");

        String[] credenciales = uri.getRawUserInfo().split(":", 2);
        String usuario = URLDecoder.decode(credenciales[0], StandardCharsets.UTF_8);
        String clave = URLDecoder.decode(credenciales[1], StandardCharsets.UTF_8);
        int puerto = uri.getPort() > 0 ? uri.getPort() : 5432;
        String base = uri.getPath() == null ? "" : uri.getPath().replaceFirst("^/", "");
        if (base.isBlank()) throw new IllegalArgumentException("A la dirección le falta el nombre de la base (después de la última /).");

        // Por internet SIEMPRE se exige TLS (la conexión va cifrada), igual que en el portal.
        // Dentro de la red privada de Railway (.railway.internal) no hay TLS, y tampoco en una base de
        // pruebas en este mismo equipo (localhost): en ninguno de los dos casos los datos salen a internet.
        String host = uri.getHost().toLowerCase();
        boolean interna = host.endsWith(".railway.internal") || host.equals("localhost") || host.equals("127.0.0.1")
                || host.equals("[::1]");
        String jdbc = "jdbc:postgresql://" + uri.getHost() + ":" + puerto + "/" + base
                + "?sslmode=" + (interna ? "disable" : "require")
                + "&connectTimeout=10&socketTimeout=30&ApplicationName=EYESOFTER-escritorio";
        return new Destino(jdbc, usuario, clave, uri.getHost(), puerto, base);
    }

    /** Abre una conexión con la dirección guardada en Configuración. Quien llama debe cerrarla (try-with-resources). */
    public static Connection abrirConexion() throws SQLException {
        return abrirConexion(AppConfig.URL_POSTGRES_SUITE);
    }

    /** Abre una conexión con una dirección dada (sirve para probarla antes de guardarla). */
    public static Connection abrirConexion(String direccion) throws SQLException {
        Destino d;
        try {
            d = interpretar(direccion);
        } catch (IllegalArgumentException e) {
            throw new SQLException(e.getMessage(), e);
        }
        Properties props = new Properties();
        props.setProperty("user", d.usuario());
        props.setProperty("password", d.clave());
        return DriverManager.getConnection(d.jdbcUrl(), props);
    }

    /**
     * "Probar conexión": se conecta, revisa que existan las tablas del portal, lista los planteles
     * y, si hay tamizajes cifrados, comprueba que la llave de cifrado sea la correcta.
     * No modifica nada en la base. Se debe llamar fuera del hilo de la interfaz (tarda unos segundos).
     */
    public static Diagnostico probar(String direccion, String claveDatos) {
        Destino d;
        try {
            d = interpretar(direccion);
        } catch (IllegalArgumentException e) {
            return new Diagnostico(false, e.getMessage(), List.of());
        }

        try (Connection c = abrirConexion(direccion)) {
            // 1. ¿Es la base del portal? Buscamos las tablas que vamos a usar.
            List<String> faltantes = new ArrayList<>();
            for (String tabla : List.of("planteles", "tutores", "alumnos", "grupos", "tamizajes", "casos")) {
                try (PreparedStatement p = c.prepareStatement("SELECT to_regclass(?) IS NOT NULL")) {
                    p.setString(1, "public." + tabla);
                    try (ResultSet r = p.executeQuery()) {
                        if (r.next() && !r.getBoolean(1)) faltantes.add(tabla);
                    }
                }
            }
            if (!faltantes.isEmpty())
                return new Diagnostico(false, "Se conectó a " + d.host() + ", pero no es la base del portal: faltan las tablas "
                        + String.join(", ", faltantes) + ".", List.of());

            // 2. Planteles activos, para que el operador elija el de este equipo.
            List<Plantel> planteles = new ArrayList<>();
            try (Statement s = c.createStatement();
                 ResultSet r = s.executeQuery("SELECT id, nombre FROM planteles WHERE activo ORDER BY nombre")) {
                while (r.next()) planteles.add(new Plantel(r.getInt(1), r.getString(2)));
            }

            // 3. Conteos rápidos, para que se vea que es la base correcta.
            int alumnos, tamizajes;
            try (Statement s = c.createStatement();
                 ResultSet r = s.executeQuery("SELECT (SELECT count(*) FROM alumnos), (SELECT count(*) FROM tamizajes)")) {
                r.next();
                alumnos = r.getInt(1);
                tamizajes = r.getInt(2);
            }

            // 4. La llave: si hay algún dato cifrado ("v1:…"), intentamos leerlo con ella.
            String llave = revisarLlave(c, claveDatos);

            String mensaje = "✓ Conectado a " + d.host() + ":" + d.puerto() + " (base " + d.base() + "). "
                    + alumnos + " alumnos y " + tamizajes + " tamizajes en el portal. " + llave;
            return new Diagnostico(true, mensaje, planteles);
        } catch (SQLException e) {
            return new Diagnostico(false, "No se pudo conectar: " + explicar(e), List.of());
        }
    }

    /** Comprueba la llave de cifrado contra un dato real ya cifrado por el portal o el servidor. */
    private static String revisarLlave(Connection c, String claveDatos) throws SQLException {
        if (claveDatos == null || claveDatos.isBlank())
            return "⚠ Falta la llave de cifrado: sin ella no se pueden guardar tamizajes.";
        CifradoDatos cifrado;
        try {
            cifrado = new CifradoDatos(claveDatos.trim());
        } catch (IllegalArgumentException e) {
            return "⚠ " + e.getMessage();
        }
        try (Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT agudeza_ojo_derecho FROM tamizajes WHERE agudeza_ojo_derecho LIKE 'v1:%' LIMIT 1")) {
            if (!r.next()) return "Llave con formato correcto (aún no hay datos cifrados para comprobarla).";
            try {
                cifrado.descifrar(r.getString(1));
                return "✓ La llave de cifrado es la correcta.";
            } catch (IllegalStateException e) {
                return "⚠ La llave de cifrado NO coincide con la del portal: los tamizajes no se podrían leer en la web.";
            }
        }
    }

    /** Convierte los errores más comunes del driver en un mensaje entendible (sin mostrar la contraseña). */
    public static String explicar(SQLException e) {
        String estado = e.getSQLState() == null ? "" : e.getSQLState();
        String msg = e.getMessage() == null ? "" : e.getMessage();
        if (estado.equals("28P01") || msg.contains("password authentication failed"))
            return "usuario o contraseña incorrectos.";
        if (estado.equals("3D000")) return "la base de datos indicada no existe.";
        if (estado.startsWith("08") || msg.contains("Connection refused") || msg.contains("timed out") || msg.contains("UnknownHost"))
            return "no se pudo llegar al servidor. Revise el internet, el host y el puerto.";
        return msg;
    }
}
