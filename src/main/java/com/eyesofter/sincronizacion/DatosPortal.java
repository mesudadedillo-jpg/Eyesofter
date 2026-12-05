package com.eyesofter.sincronizacion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * Datos EN TIEMPO REAL de la cuenta del portal con la que se inició sesión en el escritorio
 * (la misma de la web y la app, docs/API.md §6, §8, §10 y §11).
 *
 * <p>Usa el token de la SESIÓN ({@code POST /api/login}), no el del equipo: así el escritorio ve
 * exactamente lo mismo que esa cuenta ve en el portal y en la app (solo sus escuelas) y lo que
 * otros cambian en la web o en la app aparece aquí en segundos (C-RC-02, &lt; 5 s).
 * Sin conexión, o si se entró con el respaldo sin internet, no hay token y no se consulta nada.
 */
public final class DatosPortal {

    /** Aviso de la bandeja de la cuenta (la misma que ve en el portal). */
    public record Aviso(String id, String tipo, String titulo, String mensaje, String creadaEn, String leidaEn) {
        public boolean leida() { return leidaEn != null && !leidaEn.isBlank(); }
    }

    /** Bandeja: cuántos sin leer y los más recientes. */
    public record Bandeja(int noLeidas, List<Aviso> avisos) { }

    /** Tamizaje que ya está en el portal (enviado por este u otro equipo). */
    public record Tamizaje(String id, String folio, String alumno, String grado, String grupo, String fecha,
                           String semaforo, String semaforoTexto, String campana) {
        public String gradoGrupo() { return (grado + "° " + grupo).trim(); }
    }

    /** ¿El tutor ya leyó el resultado? (C-RFN-07) */
    public record Seguimiento(String notificacionId, String tutor, String alumno, String tamizajeId, String creadaEn,
                              String leidaEn, int recordatorios, List<String> entregadaPor) {
        public boolean leida() { return leidaEn != null && !leidaEn.isBlank(); }
    }

    /** Receta o comprobante de lentes que subió un tutor desde la app. */
    public record Comprobante(String id, String tamizajeId, String alumno, String tutor, String tipo, String subidoEn, String estado) { }

    /** Todo lo de una consulta. {@code error} vacío = correcto. */
    public record Instantanea(Bandeja bandeja, List<Tamizaje> tamizajes, List<Seguimiento> seguimiento,
                              List<Comprobante> comprobantes, String error, boolean sesionVencida) {
        static Instantanea fallo(String error, boolean vencida) {
            return new Instantanea(new Bandeja(0, List.of()), List.of(), List.of(), List.of(), error, vencida);
        }
        public boolean exito() { return error == null || error.isBlank(); }
    }

    private DatosPortal() { }

    /**
     * Consulta todo de una vez. Llamar FUERA del hilo de JavaFX (espera la red).
     * Si la bandeja responde 401, la sesión venció (dura 12 h para el personal) o la cuenta
     * cambió en el portal: hay que volver a iniciar sesión.
     */
    public static Instantanea consultar(String tokenSesion) {
        if (tokenSesion == null || tokenSesion.isBlank())
            return Instantanea.fallo("Se entró sin conexión con el portal: inicie sesión con internet para ver los datos en tiempo real.", false);
        ClienteSuite.Respuesta rb = ClienteSuite.conSesion(tokenSesion, "/api/notificaciones");
        if (rb.codigo() == 401) return Instantanea.fallo("La sesión del portal venció o la cuenta cambió. Cierre sesión y vuelva a entrar.", true);
        if (!rb.exito()) return Instantanea.fallo(rb.codigo() == 0 ? rb.cuerpo() : rb.mensajeError(), false);
        ClienteSuite.Respuesta rt = ClienteSuite.conSesion(tokenSesion, "/api/tamizajes");
        ClienteSuite.Respuesta rs = ClienteSuite.conSesion(tokenSesion, "/api/notificaciones/seguimiento");
        ClienteSuite.Respuesta rc = ClienteSuite.conSesion(tokenSesion, "/api/comprobantes?estado=PENDIENTE");
        StringBuilder avisos = new StringBuilder();
        for (ClienteSuite.Respuesta r : List.of(rt, rs, rc))
            if (!r.exito() && avisos.indexOf(r.mensajeError()) < 0) avisos.append(avisos.length() == 0 ? "" : " · ").append(r.mensajeError());
        return new Instantanea(bandeja(rb.cuerpo()),
                rt.exito() ? tamizajes(rt.cuerpo()) : List.of(),
                rs.exito() ? seguimiento(rs.cuerpo()) : List.of(),
                rc.exito() ? comprobantes(rc.cuerpo()) : List.of(),
                avisos.toString(), false);
    }

    /** {@code POST /api/notificaciones/{id}/leida}: cuenta como leída también en el portal y la app. */
    public static boolean marcarLeida(String tokenSesion, String id) {
        if (tokenSesion == null || tokenSesion.isBlank() || id == null || id.isBlank()) return false;
        return ClienteSuite.postConSesion(tokenSesion, "/api/notificaciones/" + id + "/leida").exito();
    }

    // ------------------------------------------------------------------ lectura del JSON

    static Bandeja bandeja(String json) {
        JsonObject o = objeto(json);
        List<Aviso> lista = new ArrayList<>();
        JsonArray arr = o.has("notificaciones") && o.get("notificaciones").isJsonArray() ? o.getAsJsonArray("notificaciones") : new JsonArray();
        for (JsonElement e : arr) {
            if (!e.isJsonObject()) continue;
            JsonObject n = e.getAsJsonObject();
            lista.add(new Aviso(texto(n, "id"), texto(n, "tipo"), texto(n, "titulo"), texto(n, "mensaje"), texto(n, "creadaEn"), texto(n, "leidaEn")));
        }
        int noLeidas = o.has("noLeidas") && !o.get("noLeidas").isJsonNull() ? o.get("noLeidas").getAsInt()
                : (int) lista.stream().filter(a -> !a.leida()).count();
        return new Bandeja(noLeidas, lista);
    }

    static List<Tamizaje> tamizajes(String json) {
        List<Tamizaje> lista = new ArrayList<>();
        for (JsonObject t : objetos(json))
            lista.add(new Tamizaje(texto(t, "id"), texto(t, "folio"), texto(t, "alumnoNombre"), texto(t, "grado"), texto(t, "grupo"),
                    texto(t, "fecha"), texto(t, "semaforo"), texto(t, "semaforoTexto"), texto(t, "campana")));
        return lista;
    }

    static List<Seguimiento> seguimiento(String json) {
        List<Seguimiento> lista = new ArrayList<>();
        for (JsonObject s : objetos(json)) {
            List<String> canales = new ArrayList<>();
            if (s.has("entregadaPor") && s.get("entregadaPor").isJsonArray())
                for (JsonElement c : s.getAsJsonArray("entregadaPor")) if (!c.isJsonNull()) canales.add(c.getAsString());
            int recordatorios = s.has("recordatoriosEnviados") && !s.get("recordatoriosEnviados").isJsonNull() ? s.get("recordatoriosEnviados").getAsInt() : 0;
            lista.add(new Seguimiento(texto(s, "notificacionId"), texto(s, "tutor"), texto(s, "alumno"), texto(s, "tamizajeId"),
                    texto(s, "creadaEn"), texto(s, "leidaEn"), recordatorios, canales));
        }
        return lista;
    }

    static List<Comprobante> comprobantes(String json) {
        List<Comprobante> lista = new ArrayList<>();
        for (JsonObject c : objetos(json))
            lista.add(new Comprobante(texto(c, "id"), texto(c, "tamizajeId"), texto(c, "alumno"), texto(c, "tutor"),
                    texto(c, "tipo"), texto(c, "subidoEn"), texto(c, "estado")));
        return lista;
    }

    private static JsonObject objeto(String json) {
        try {
            JsonElement e = JsonParser.parseString(json == null ? "" : json);
            return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (Exception e) { return new JsonObject(); }
    }

    private static List<JsonObject> objetos(String json) {
        List<JsonObject> lista = new ArrayList<>();
        try {
            JsonElement e = JsonParser.parseString(json == null ? "" : json);
            if (e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) if (x.isJsonObject()) lista.add(x.getAsJsonObject());
        } catch (Exception ignorada) { }
        return lista;
    }

    private static String texto(JsonObject o, String campo) {
        return o.has(campo) && !o.get(campo).isJsonNull() ? o.get(campo).getAsString() : "";
    }
}
