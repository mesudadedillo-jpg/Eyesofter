package com.eyesofter.ui;

import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.Stage;

/** El cierre siempre se confirma: la X de Windows abre este aviso antes de cerrar la app. */
final class ConfirmacionSalida {
    private ConfirmacionSalida() { }
    static void mostrar(Stage stage) {
        // Solo se habla de "la prueba" cuando de verdad hay una evaluación en curso.
        String mensaje = SesionEvaluacion.estaActiva()
                ? "Hay una evaluación en curso: si sales, se cancelará. Tu sesión queda abierta para la próxima vez."
                : "Tu sesión queda abierta: la próxima vez entrarás directo al panel.";
        ButtonType salir = new ButtonType("Salir", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        Alert aviso = new Alert(Alert.AlertType.CONFIRMATION, mensaje, ButtonType.CANCEL, salir);
        aviso.setHeaderText("¿Salir de EYESOFTER?");
        AvisoEnVentana.mostrar(aviso).filter(r -> r == salir).ifPresent(r -> Platform.exit());
    }
}
