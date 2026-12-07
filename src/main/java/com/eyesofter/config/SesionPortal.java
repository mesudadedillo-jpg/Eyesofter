package com.eyesofter.config;

import com.eyesofter.sincronizacion.ClienteSuite;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/**
 * Inicio de sesión con las cuentas del PORTAL (las mismas de la web y la app móvil, guardadas
 * en PostgreSQL). El escritorio nunca se conecta directo a la base: pregunta al servidor de
 * EYESOFTER Suite ({@code POST /api/login} o {@code /api/login/google}), que aplica las mismas
 * reglas que la web (bloqueo por intentos, cuenta desactivada, verificación en dos pasos).
 *
 * <p><b>Respaldo sin internet:</b> cuando el servidor responde, se guarda en este equipo la
 * ÚLTIMA cuenta que entró (correo, nombre, rol y un hash PBKDF2 de su contraseña, nunca la
 * contraseña). Si después no hay conexión, esa misma cuenta puede entrar con la misma
 * contraseña durante {@link #DIAS_RESPALDO} días. Ninguna otra cuenta entra sin conexión.
 */
public final class SesionPortal {

    /** Cuenta que tiene la sesión abierta. */
    public record Cuenta(String correo, String nombre, String rol) {
        /** "Dirección" / "Enfermería" para mostrarlo en la barra superior. */
        public String rolVisible() {
            return switch (rol) {
                case "ADMINISTRADOR" -> "Dirección";
                case "SUPERVISOR" -> "Enfermería";
                default -> rol;
            };
        }
    }

    /**
     * Resultado de un intento. {@code clave} es la clave del servidor (REQUIERE_2FA, …) para que
     * la pantalla reaccione sin leer el texto; {@code sinConexion} = entró con el respaldo local.
     */
    public record Resultado(boolean exito, String mensaje, String clave, Cuenta cuenta, boolean sinConexion) {
        static Resultado error(String mensaje, String clave) { return new Resultado(false, mensaje, clave == null ? "" : clave, null, false); }
        static Resultado ok(Cuenta c, boolean sinConexion) { return new Resultado(true, "", "", c, sinConexion); }
        public boolean requiereCodigo() { return "REQUIERE_2FA".equals(clave) || "CODIGO_2FA_INVALIDO".equals(clave); }
    }

    /** Días que sirve el respaldo sin internet desde el último inicio de sesión en línea. */
    public static final int DIAS_RESPALDO = 30;
    /**
     * El sistema de escritorio es del personal escolar: Dirección ("ADMINISTRADOR") y
     * Enfermería ("SUPERVISOR"), con los nombres de rol que devuelve el servidor (API.md §3).
     */
    private static final Set<String> ROLES_PERMITIDOS = Set.of("ADMINISTRADOR", "SUPERVISOR");
    private static final String ARCHIVO = "sesion_portal.properties";

    private static Cuenta actual;
    /** JWT del portal (solo en memoria; no se guarda en disco). */
    private static String token = "";

    private SesionPortal() { }

    public static Cuenta actual() { return actual; }
    public static String token() { return token; }

    public static void cerrar() {
        actual = null;
        token = "";
    }

    /** Lo usa {@link SesionGuardada} para volver a abrir la sesión guardada al iniciar la app. */
    static void restaurar(Cuenta cuenta, String tokenGuardado) {
        actual = cuenta;
        token = tokenGuardado == null ? "" : tokenGuardado;
    }

    /** Solo Dirección y Enfermería usan el escritorio (también al recuperar una sesión guardada). */
    static boolean rolPermitido(String rol) {
        return rol != null && ROLES_PERMITIDOS.contains(rol);
    }

    /** ¿Parece un correo? Los usuarios locales (root, etc.) no llevan "@". */
    public static boolean esCorreo(String usuario) {
        return usuario != null && usuario.contains("@");
    }

    /** Correo y contraseña. Llamar fuera del hilo de JavaFX: espera la red. */
    public static Resultado iniciar(String correo, String contrasena, String codigo) {
        String c = correo.trim().toLowerCase(Locale.ROOT);
        ClienteSuite.Respuesta r = ClienteSuite.login(c, contrasena, codigo);
        if (sinServidor(r)) return respaldo(c, contrasena);
        return procesar(r, contrasena);
    }

    /** Con el ID token que dio Google. Sin conexión no hay respaldo: Google necesita internet. */
    public static Resultado iniciarConGoogle(String idToken, String codigo) {
        ClienteSuite.Respuesta r = ClienteSuite.loginGoogle(idToken, codigo);
        if (sinServidor(r)) return Resultado.error("No hay conexión con el servidor. Para entrar con Google se necesita internet; "
                + "sin conexión entra con tu correo y contraseña.", "SIN_CONEXION");
        return procesar(r, null);
    }

    /** 0 = no hubo respuesta (sin red); 502-504 = el servidor no está disponible. */
    private static boolean sinServidor(ClienteSuite.Respuesta r) {
        return r.codigo() == 0 || r.codigo() == 502 || r.codigo() == 504
                || (r.codigo() == 503 && !"GOOGLE_NO_CONFIGURADO".equals(r.clave()));
    }

    private static Resultado procesar(ClienteSuite.Respuesta r, String contrasena) {
        if (!r.exito()) {
            String mensaje = r.codigo() == 401 && r.clave().isBlank() ? "Correo o contraseña incorrectos." : r.mensajeError();
            return Resultado.error(mensaje, r.clave());
        }
        JsonObject j = r.json();
        JsonObject u = j.has("user") ? j.getAsJsonObject("user") : new JsonObject();
        Cuenta cuenta = new Cuenta(texto(u, "username").toLowerCase(Locale.ROOT), texto(u, "fullName"), texto(u, "role"));
        if (!ROLES_PERMITIDOS.contains(cuenta.rol()))
            return Resultado.error("El sistema de escritorio es para el personal de la escuela (Dirección o Enfermería). "
                    + "Tutores y especialistas usan la app o el portal web.", "ROL_NO_PERMITIDO");
        actual = cuenta;
        token = texto(j, "token");
        guardarRespaldo(cuenta, contrasena);
        return Resultado.ok(cuenta, false);
    }

    // ---------- Respaldo sin internet ----------

    private static Resultado respaldo(String correo, String contrasena) {
        Properties p = leer();
        String guardado = p.getProperty("correo", "");
        String hash = p.getProperty("hash", "");
        Instant fecha;
        try { fecha = Instant.parse(p.getProperty("fecha", "")); } catch (Exception e) { fecha = Instant.EPOCH; }
        boolean vigente = Duration.between(fecha, Instant.now()).toDays() <= DIAS_RESPALDO;
        if (!correo.equals(guardado) || hash.isBlank() || !vigente)
            return Resultado.error("No hay conexión con el servidor. Sin internet solo puede entrar la última cuenta que inició sesión "
                    + "en este equipo (en los últimos " + DIAS_RESPALDO + " días).", "SIN_CONEXION");
        // Mismo bloqueo por intentos que las cuentas locales (3 fallos = 15 min).
        long bloqueo = ConfiguracionUsuarios.minutosBloqueo(correo);
        if (bloqueo > 0) return Resultado.error("Cuenta bloqueada por intentos fallidos. Intente de nuevo en " + bloqueo + " minuto(s).", "BLOQUEADA");
        if (!ConfiguracionUsuarios.coincide(hash, contrasena)) {
            ConfiguracionUsuarios.registrarFalloExterno(correo);
            return Resultado.error("Correo o contraseña incorrectos.", "");
        }
        actual = new Cuenta(correo, p.getProperty("nombre", correo), p.getProperty("rol", ""));
        token = "";
        return Resultado.ok(actual, true);
    }

    /** Con Google no hay contraseña: se conserva el hash anterior si es la misma cuenta. */
    private static void guardarRespaldo(Cuenta cuenta, String contrasena) {
        Properties p = leer();
        boolean mismaCuenta = cuenta.correo().equals(p.getProperty("correo"));
        String hash = contrasena != null ? ConfiguracionUsuarios.hash(contrasena) : (mismaCuenta ? p.getProperty("hash", "") : "");
        Properties nuevo = new Properties();
        nuevo.setProperty("correo", cuenta.correo());
        nuevo.setProperty("nombre", cuenta.nombre());
        nuevo.setProperty("rol", cuenta.rol());
        nuevo.setProperty("hash", hash);
        nuevo.setProperty("fecha", Instant.now().toString());
        try (FileOutputStream salida = new FileOutputStream(archivo())) {
            nuevo.store(salida, "Ultima cuenta del portal que entro en este equipo (respaldo sin internet). No contiene la contrasena.");
        } catch (IOException e) {
            System.err.println("[SESION] No se pudo guardar el respaldo: " + e.getMessage());
        }
    }

    private static Properties leer() {
        Properties p = new Properties();
        File f = archivo();
        if (f.exists()) {
            try (FileInputStream entrada = new FileInputStream(f)) { p.load(entrada); } catch (IOException ignorada) { }
        }
        return p;
    }

    private static File archivo() {
        return new File(System.getProperty("eyesofter.home", "."), ARCHIVO);
    }

    private static String texto(JsonObject o, String campo) {
        return o.has(campo) && !o.get(campo).isJsonNull() ? o.get(campo).getAsString() : "";
    }
}
