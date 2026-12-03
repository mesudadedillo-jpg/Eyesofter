package com.eyesofter.sincronizacion;

import com.eyesofter.config.AppConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.awt.Desktop;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * "Iniciar sesión con Google" en el escritorio, con el método que Google indica para
 * aplicaciones de escritorio (OAuth 2.0 para apps instaladas, "loopback" + PKCE):
 * <ol>
 *   <li>Se abre un mini servidor web SOLO en esta computadora (127.0.0.1, puerto libre).</li>
 *   <li>Se abre el navegador en la página de Google. La persona elige su cuenta allí: la
 *       contraseña de Google nunca pasa por EYESOFTER.</li>
 *   <li>Google regresa al mini servidor con un código de un solo uso.</li>
 *   <li>El código se cambia por un "ID token" (con el verificador PKCE, para que nadie que
 *       intercepte el código pueda usarlo) y el token se manda al servidor de EYESOFTER
 *       ({@code POST /api/login/google}), que decide si la cuenta puede entrar.</li>
 * </ol>
 * Necesita un cliente OAuth de tipo "App de escritorio" en Google Cloud
 * ({@link AppConfig#GOOGLE_CLIENT_ID_ESCRITORIO}). En este tipo de cliente Google entrega un
 * "secreto" que, según su propia documentación, no se considera secreto (va dentro de la app).
 */
public final class GoogleEscritorio {

    private static final String AUTORIZAR = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String TOKEN = "https://oauth2.googleapis.com/token";
    /** Tiempo máximo para que la persona elija su cuenta en el navegador. */
    private static final Duration ESPERA = Duration.ofMinutes(3);

    private GoogleEscritorio() { }

    /** ¿Hay cliente de Google configurado en este equipo? Si no, el botón avisa en vez de abrir el navegador. */
    public static boolean configurado() {
        return !AppConfig.GOOGLE_CLIENT_ID_ESCRITORIO.isBlank();
    }

    /**
     * Hace todo el recorrido y devuelve el ID token de Google. Bloquea hasta que la persona
     * termine (máx. 3 min): llamar fuera del hilo de JavaFX.
     * @throws IllegalStateException con un mensaje para la persona si algo falla o se cancela.
     */
    public static String obtenerIdToken() {
        if (!configurado()) throw new IllegalStateException("El inicio con Google no está configurado en este equipo. "
                + "Pide que agreguen el ID de cliente de Google en la configuración, o entra con tu correo y contraseña.");
        String verificador = aleatorio(48);
        String estado = aleatorio(24);
        CompletableFuture<Map<String, String>> respuesta = new CompletableFuture<>();
        HttpServer servidor;
        try {
            servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo preparar el inicio con Google en este equipo.");
        }
        servidor.createContext("/", intercambio -> {
            Map<String, String> q = parametros(intercambio.getRequestURI().getRawQuery());
            boolean valido = estado.equals(q.get("state"));
            String html = "<!doctype html><meta charset=utf-8><title>EYESOFTER</title>"
                    + "<body style=\"font-family:Montserrat,Segoe UI,sans-serif;background:#F2F7FF;color:#0F2054;display:grid;place-items:center;height:100vh;margin:0\">"
                    + "<div style=\"background:#fff;border-radius:16px;padding:32px 40px;box-shadow:0 8px 24px rgba(0,74,173,.10);text-align:center\">"
                    + "<h2 style=\"margin:0 0 8px\">" + (valido && q.containsKey("code") ? "Listo" : "No se completó") + "</h2>"
                    + "<p>Ya puedes cerrar esta pestaña y volver a EYESOFTER.</p></div>";
            byte[] cuerpo = html.getBytes(StandardCharsets.UTF_8);
            intercambio.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            intercambio.sendResponseHeaders(200, cuerpo.length);
            try (OutputStream os = intercambio.getResponseBody()) { os.write(cuerpo); }
            // La primera respuesta con el "state" correcto es la que vale.
            if (valido) respuesta.complete(q);
        });
        servidor.start();
        String redireccion = "http://127.0.0.1:" + servidor.getAddress().getPort() + "/";
        try {
            String url = AUTORIZAR + "?response_type=code"
                    + "&client_id=" + cod(AppConfig.GOOGLE_CLIENT_ID_ESCRITORIO)
                    + "&redirect_uri=" + cod(redireccion)
                    + "&scope=" + cod("openid email profile")
                    + "&code_challenge=" + reto(verificador) + "&code_challenge_method=S256"
                    + "&state=" + estado
                    // Computadoras compartidas de la escuela: que siempre pregunte qué cuenta usar (igual que el portal).
                    + "&prompt=select_account";
            abrirNavegador(url);
            Map<String, String> q = respuesta.get(ESPERA.toSeconds(), TimeUnit.SECONDS);
            if (q.containsKey("error")) throw new IllegalStateException("access_denied".equals(q.get("error"))
                    ? "Cancelaste el inicio de sesión con Google." : "Google no completó el inicio de sesión (" + q.get("error") + ").");
            String codigo = q.get("code");
            if (codigo == null || codigo.isBlank()) throw new IllegalStateException("Google no devolvió el código de acceso.");
            return cambiarPorIdToken(codigo, verificador, redireccion);
        } catch (TimeoutException e) {
            throw new IllegalStateException("Se agotó el tiempo para elegir la cuenta de Google. Vuelve a intentarlo.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Se canceló el inicio con Google.");
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo completar el inicio con Google: " + e.getMessage());
        } finally {
            servidor.stop(0);
        }
    }

    private static String cambiarPorIdToken(String codigo, String verificador, String redireccion) throws Exception {
        String cuerpo = "grant_type=authorization_code"
                + "&code=" + cod(codigo)
                + "&client_id=" + cod(AppConfig.GOOGLE_CLIENT_ID_ESCRITORIO)
                + (AppConfig.GOOGLE_CLIENT_SECRET_ESCRITORIO.isBlank() ? "" : "&client_secret=" + cod(AppConfig.GOOGLE_CLIENT_SECRET_ESCRITORIO))
                + "&redirect_uri=" + cod(redireccion)
                + "&code_verifier=" + cod(verificador);
        HttpResponse<String> r = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(TOKEN))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo)).build(), HttpResponse.BodyHandlers.ofString());
        JsonObject j;
        try { j = JsonParser.parseString(r.body()).getAsJsonObject(); } catch (Exception e) { j = new JsonObject(); }
        if (r.statusCode() != 200 || !j.has("id_token"))
            throw new IllegalStateException("Google rechazó el código de acceso"
                    + (j.has("error_description") ? ": " + j.get("error_description").getAsString() : ".") );
        return j.get("id_token").getAsString();
    }

    /** Abre el navegador predeterminado de Windows. */
    private static void abrirNavegador(String url) throws Exception {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(URI.create(url));
        } else {
            new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
        }
    }

    /** Texto aleatorio seguro en Base64 para URL (verificador PKCE y "state"). */
    private static String aleatorio(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /** PKCE S256: Base64URL(SHA-256(verificador)). */
    private static String reto(String verificador) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(verificador.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(h);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String cod(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

    private static Map<String, String> parametros(String consulta) {
        Map<String, String> m = new HashMap<>();
        if (consulta == null) return m;
        for (String par : consulta.split("&")) {
            int i = par.indexOf('=');
            if (i > 0) m.put(URLDecoder.decode(par.substring(0, i), StandardCharsets.UTF_8), URLDecoder.decode(par.substring(i + 1), StandardCharsets.UTF_8));
        }
        return m;
    }
}
