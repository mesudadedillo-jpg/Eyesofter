package com.eyesofter.ui;

import javafx.stage.Stage;

/**
 * Configura la ventana principal como una ventana normal de Windows, con su barra de
 * título y los botones minimizar, maximizar/restaurar y cerrar.
 *
 * <p>Antes la aplicación funcionaba en "modo kiosco" (sin barra, siempre en pantalla
 * completa y sin poder minimizarse). Se cambió para que se pueda usar como cualquier
 * otro programa. La prueba visual no depende del tamaño de la ventana: el tamaño de
 * los optotipos se calcula con el DPI y la escala de la pantalla, no con el ancho de
 * la ventana.</p>
 *
 * <p>Varias pantallas llaman a {@link #aplicar(Stage)} cada vez que se muestran. La
 * configuración solo se hace la primera vez para esa ventana; así, si la persona la
 * restauró a un tamaño menor, cambiar de pantalla no la vuelve a maximizar.</p>
 */
public final class VentanaPrincipal {
    private static Stage instalado;

    /** Tamaño mínimo para que los formularios no queden aplastados al restaurar la ventana. */
    private static final double ANCHO_MINIMO = 1024;
    private static final double ALTO_MINIMO = 680;

    private VentanaPrincipal() { }

    /** La ventana principal de la app (o null si todavía no se abre). La usa AvisoEnVentana. */
    public static Stage principal() { return instalado; }

    /**
     * Cambia la escena completa de la ventana SIN perder su tamaño.
     *
     * <p>Problema: cuando una pantalla hace {@code stage.setScene(new Scene(...))} sobre una
     * ventana maximizada, JavaFX la encoge al tamaño "preferido" del formulario nuevo, aunque
     * Windows la sigue marcando como maximizada (se veía angosta y pegada a la izquierda, con
     * el escritorio a un lado). Aquí se recuerda cómo estaba la ventana y se deja igual:
     * si estaba maximizada se vuelve a maximizar; si no, se le regresan posición y tamaño.</p>
     */
    public static void cambiarEscena(Stage stage, javafx.scene.Scene escena) {
        boolean maximizada = stage.isMaximized();
        boolean conTamano = stage.getScene() != null && stage.getWidth() > 0;
        double x = stage.getX(), y = stage.getY(), ancho = stage.getWidth(), alto = stage.getHeight();

        stage.setScene(escena);

        if (maximizada) {
            // Quitar y volver a poner el maximizado obliga a JavaFX a ocupar toda el área de trabajo.
            stage.setMaximized(false);
            stage.setMaximized(true);
        } else if (conTamano) {
            stage.setX(x);
            stage.setY(y);
            stage.setWidth(ancho);
            stage.setHeight(alto);
        }
    }

    public static void aplicar(Stage stage) {
        if (instalado == stage) return;   // ya se configuró esta ventana
        instalado = stage;

        stage.setResizable(true);
        stage.setMinWidth(ANCHO_MINIMO);
        stage.setMinHeight(ALTO_MINIMO);
        stage.setMaximized(true);         // arranca maximizada, con la barra de Windows visible

        // El botón X de Windows pide la misma confirmación que el botón "Salir" de la app,
        // para no cancelar una prueba activa por accidente.
        stage.setOnCloseRequest(evento -> {
            evento.consume();             // evita que la ventana se cierre sola
            ConfirmacionSalida.mostrar(stage);
        });
    }
}
