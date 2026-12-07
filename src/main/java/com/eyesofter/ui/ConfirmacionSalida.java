package com.eyesofter.ui;

import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.Stage;

/** El cierre siempre se confirma: la X de Windows abre este aviso antes de cerrar la app. */
final class ConfirmacionSalida {
    private ConfirmacionSalida() { }
    static void mostrar(Stage stage) {
        Alert aviso = new Alert(Alert.AlertType.CONFIRMATION,
                "La aplicación se cerrará y la prueba activa se cancelará. ¿Deseas salir?", ButtonType.CANCEL, ButtonType.OK);
        aviso.setHeaderText("Salir de EYESOFTER");
        AvisoEnVentana.mostrar(aviso).filter(r -> r == ButtonType.OK).ifPresent(r -> Platform.exit());
    }
}
