package com.eyesofter.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Properties;

/**
 * Mantiene la sesión abierta aunque se cierre la aplicación (como "recordarme" en un navegador).
 *
 * <p>Al iniciar sesión se guarda en {@code ~/.eyesofter/sesion_abierta.properties} QUIÉN entró
 * (y, si es una cuenta del portal, su token del servidor). Al abrir otra vez la app, la pantalla
 * de inicio ({@code ControladorSplash}) llama a {@link #restaurar()} y, si la sesión sigue
 * siendo válida, entra directo al panel sin pedir la contraseña.
 *
 * <p>La sesión se pierde solo cuando:
 * <ul>
 *   <li>la persona pulsa «Cerrar sesión» ({@link #borrar()});</li>
 *   <li>pasan {@link #DIAS_MAXIMOS} días desde el último inicio de sesión con contraseña;</li>
 *   <li>el usuario local ya no existe en este equipo (por ejemplo, se borró).</li>
 * </ul>
 *
 * <p><b>Seguridad:</b> nunca se guarda la contraseña. El token del portal se guarda tal cual en la
 * carpeta del usuario de Windows (la misma donde ya vive el token del equipo), así que solo esa
 * cuenta de Windows puede leerlo. Si el token ya venció, la sesión se recupera igual, pero sin
 * token: funciona como el modo «sin conexión» (lo local sirve; «Portal en vivo» pedirá entrar de nuevo).
 */
public final class SesionGuardada {

    /** Igual que el respaldo sin internet de {@link SesionPortal}: 30 días. */
    public static final int DIAS_MAXIMOS = SesionPortal.DIAS_RESPALDO;
    private static final String ARCHIVO = "sesion_abierta.properties";

    private SesionGuardada() { }

    /** Cuenta del portal (Dirección o Enfermería). {@code token} puede venir vacío si entró sin conexión. */
    public static void guardarPortal(SesionPortal.Cuenta cuenta, String token) {
        if (cuenta == null) return;
        Properties p = new Properties();
        p.setProperty("tipo", "portal");
        p.setProperty("correo", cuenta.correo());
        p.setProperty("nombre", cuenta.nombre());
        p.setProperty("rol", cuenta.rol());
        p.setProperty("token", token == null ? "" : token);
        p.setProperty("fecha", Instant.now().toString());
        escribir(p);
    }

    /** Usuario local del equipo (root u otro creado en «Agregar usuario local»). */
    public static void guardarLocal(String usuario) {
        if (usuario == null || usuario.isBlank()) return;
        Properties p = new Properties();
        p.setProperty("tipo", "local");
        p.setProperty("usuario", usuario);
        p.setProperty("fecha", Instant.now().toString());
        escribir(p);
    }

    /** «Cerrar sesión»: la próxima vez que se abra la app pedirá usuario y contraseña. */
    public static void borrar() {
        File f = archivo();
        if (f.exists() && !f.delete()) System.err.println("[SESION] No se pudo borrar la sesión guardada.");
    }

    /**
     * Si hay una sesión guardada y válida, la vuelve a dejar abierta y devuelve {@code true}.
     * Si no, borra lo que hubiera y devuelve {@code false} (se muestra la pantalla de acceso).
     * Llamar después de {@code ConfiguracionUsuarios.cargar()}.
     */
    public static boolean restaurar() {
        File f = archivo();
        if (!f.exists()) return false;
        Properties p = new Properties();
        try (FileInputStream entrada = new FileInputStream(f)) { p.load(entrada); }
        catch (IOException e) { return false; }

        Instant fecha;
        try { fecha = Instant.parse(p.getProperty("fecha", "")); } catch (Exception e) { fecha = Instant.EPOCH; }
        if (Duration.between(fecha, Instant.now()).toDays() > DIAS_MAXIMOS) { borrar(); return false; }

        switch (p.getProperty("tipo", "")) {
            case "portal" -> {
                String correo = p.getProperty("correo", "");
                String rol = p.getProperty("rol", "");
                if (correo.isBlank() || !SesionPortal.rolPermitido(rol)) { borrar(); return false; }
                String token = p.getProperty("token", "");
                if (tokenVencido(token)) token = "";   // la sesión sigue, pero como «sin conexión»
                SesionPortal.Cuenta cuenta = new SesionPortal.Cuenta(correo, p.getProperty("nombre", correo), rol);
                SesionPortal.restaurar(cuenta, token);
                ConfiguracionUsuarios.setUsuarioSesionActual(correo);
                return true;
            }
            case "local" -> {
                String usuario = p.getProperty("usuario", "");
                // Si el usuario se borró, o el equipo volvió a root/root (contraseña de fábrica
                // que hay que cambiar), se pide entrar de nuevo.
                if (!ConfiguracionUsuarios.listarUsuarios().contains(usuario)
                        || ConfiguracionUsuarios.conservaCredencialesIniciales()) { borrar(); return false; }
                SesionPortal.cerrar();
                ConfiguracionUsuarios.setUsuarioSesionActual(usuario);
                return true;
            }
            default -> { borrar(); return false; }
        }
    }

    /**
     * Un JWT tiene tres partes separadas por puntos; la de en medio es JSON (en Base64) y trae
     * "exp": el segundo (desde 1970) en que vence. Aquí solo se LEE esa fecha para no usar un
     * token muerto; quien decide si es válido sigue siendo el servidor.
     */
    static boolean tokenVencido(String token) {
        if (token == null || token.isBlank()) return true;
        try {
            String[] partes = token.split("\\.");
            if (partes.length < 2) return true;
            String json = new String(Base64.getUrlDecoder().decode(partes[1]), StandardCharsets.UTF_8);
            JsonObject datos = JsonParser.parseString(json).getAsJsonObject();
            if (!datos.has("exp")) return false;   // sin fecha de vencimiento: que decida el servidor
            // Un minuto de margen para no usarlo justo cuando está por vencer.
            return Instant.ofEpochSecond(datos.get("exp").getAsLong()).isBefore(Instant.now().plusSeconds(60));
        } catch (Exception e) {
            return true;
        }
    }

    private static void escribir(Properties p) {
        try (FileOutputStream salida = new FileOutputStream(archivo())) {
            p.store(salida, "Sesion abierta de EYESOFTER (se borra al cerrar sesion). No contiene la contrasena.");
        } catch (IOException e) {
            System.err.println("[SESION] No se pudo guardar la sesión: " + e.getMessage());
        }
    }

    private static File archivo() {
        return new File(System.getProperty("eyesofter.home", "."), ARCHIVO);
    }
}
