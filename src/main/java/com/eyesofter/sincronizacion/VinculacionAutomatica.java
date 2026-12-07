package com.eyesofter.sincronizacion;

import com.eyesofter.config.AppConfig;

/**
 * Al iniciar sesión con una cuenta del portal (Dirección o Enfermería), si este equipo aún no
 * está vinculado —o su vinculación ya no sirve— se vincula solo con ESA cuenta. Antes había que
 * ir a Configuración y aprobarlo en el navegador, y muchas personas creían que con iniciar sesión
 * bastaba: entraban, pero la búsqueda de alumnos, la jornada por grupo y los envíos no funcionaban.
 */
public final class VinculacionAutomatica {
    private VinculacionAutomatica() { }

    /** Resultado para mostrarlo al usuario. {@code cambio} = se acaba de vincular. */
    public record Resultado(boolean vinculado, boolean cambio, String mensaje) { }

    /** Llamar FUERA del hilo de JavaFX (espera la red). */
    public static Resultado asegurar(String tokenSesion) {
        if (tokenSesion == null || tokenSesion.isBlank())
            return new Resultado(!AppConfig.TOKEN_EQUIPO.isBlank(), false, "");
        if (!AppConfig.TOKEN_EQUIPO.isBlank()) {
            ClienteSuite.Respuesta eq = ClienteSuite.equipo();
            if (eq.exito() || eq.codigo() == 0) {   // vigente (o sin red: no se toca)
                DescargaPortal.pedirAhora();        // al entrar, traer de inmediato lo del portal
                return new Resultado(true, false, "");
            }
        }
        ClienteSuite.Respuesta r = ClienteSuite.vincularConSesion(tokenSesion, AppConfig.NOMBRE_EQUIPO);
        if (r.exito() && r.json().has("token")) {
            var j = r.json();
            AppConfig.TOKEN_EQUIPO = j.get("token").getAsString();
            AppConfig.VINCULADO_POR = j.has("usuario") ? j.get("usuario").getAsString() : "";
            AppConfig.guardar();
            ColaSincronizacion.reintentarTodo();
            DescargaPortal.pedirAhora();
            return new Resultado(true, true, "Este equipo quedó conectado a la escuela con tu cuenta (" + AppConfig.VINCULADO_POR
                    + "). Ya puedes buscar alumnos del portal, usar la jornada por grupo y enviar tamizajes.");
        }
        if (r.codigo() == 404)
            return new Resultado(false, false, "El servidor aún no permite conectar el equipo con la sesión. Conéctalo en Configuración → Conexión con EYESOFTER Suite.");
        return new Resultado(false, false, "Este equipo NO está conectado a la escuela: " + r.mensajeError());
    }
}
