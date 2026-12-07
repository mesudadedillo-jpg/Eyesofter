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
