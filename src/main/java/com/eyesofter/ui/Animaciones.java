package com.eyesofter.ui;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.TranslateTransition;
import javafx.event.EventTarget;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.util.Duration;

/**
 * Animaciones de interacción parecidas a las del portal web (site.css):
 * <ul>
 *   <li>Botones: crecen un poco al pasar el mouse y se "hunden" al presionarlos
 *       (en la web: {@code transform: translateY(-1px)} y {@code scale(.97)}).</li>
 *   <li>Tarjetas y pantallas: entran subiendo y apareciendo (fade + slide).</li>
 *   <li>Errores: una pequeña sacudida.</li>
 *   <li>Avisos: un mensaje flotante abajo que desaparece solo (como los "toast" de la web).</li>
 * </ul>
 * JavaFX no tiene "transition" en CSS, así que se hacen con las clases de javafx.animation.
 * Todas son cortas (120-320 ms) para no estorbar el trabajo.
 */
public final class Animaciones {

    /** Curva "ease-out" parecida a cubic-bezier(.2,.8,.2,1) de la web: rápida al inicio, suave al final. */
    private static final Interpolator SALIDA_SUAVE = Interpolator.SPLINE(0.2, 0.8, 0.2, 1.0);
    private static final String YA_INSTALADO = "eyesofter.animaciones";

    private Animaciones() { }

    /**
     * Instala las animaciones de los botones en TODA la escena, una sola vez. Se usa un filtro de
     * eventos en la escena (y no un listener por botón) para que también funcione con los botones
     * que se crean después, por ejemplo los de las tablas o las vistas que se cargan en el panel.
     */
    public static void instalarEn(Scene escena) {
        if (escena == null || escena.getProperties().containsKey(YA_INSTALADO)) return;
        escena.getProperties().put(YA_INSTALADO, true);
        escena.addEventFilter(MouseEvent.MOUSE_ENTERED_TARGET, e -> {
            ButtonBase b = boton(e.getTarget());
            if (b != null && e.getTarget() == b) escalar(b, 1.02);
        });
        escena.addEventFilter(MouseEvent.MOUSE_EXITED_TARGET, e -> {
            ButtonBase b = boton(e.getTarget());
            if (b != null && e.getTarget() == b) escalar(b, 1.0);
        });
        escena.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            ButtonBase b = boton(e.getTarget());
            if (b != null && !b.isDisabled()) escalar(b, 0.97);
        });
        escena.addEventFilter(MouseEvent.MOUSE_RELEASED, e -> {
            ButtonBase b = boton(e.getTarget());
            if (b != null) escalar(b, b.isHover() ? 1.02 : 1.0);
        });
    }

    /** Para la pantalla de acceso, que se muestra antes de tener escena: se instala al tenerla. */
    public static void aplicarABotones(Parent raiz) {
        raiz.sceneProperty().addListener((o, antes, escena) -> instalarEn(escena));
        if (raiz.getScene() != null) instalarEn(raiz.getScene());
    }

    /** El botón que recibió el evento (o el que contiene el texto/ícono donde se hizo clic). */
    private static ButtonBase boton(EventTarget destino) {
        Node n = destino instanceof Node nodo ? nodo : null;
        for (int i = 0; n != null && i < 4; i++, n = n.getParent()) {
            if (n instanceof ButtonBase b) return b;
        }
        return null;
    }

    private static void escalar(Node n, double a) {
        if (n.isDisabled()) a = 1.0;
        ScaleTransition t = new ScaleTransition(Duration.millis(120), n);
        t.setToX(a);
        t.setToY(a);
        t.setInterpolator(SALIDA_SUAVE);
        t.play();
    }

    /** Entrada de una tarjeta o pantalla: sube 14 px mientras aparece (320 ms). */
    public static void entrada(Node n) {
        if (n == null) return;
        n.setOpacity(0);
        n.setTranslateY(14);
        FadeTransition f = new FadeTransition(Duration.millis(320), n);
        f.setToValue(1);
        TranslateTransition t = new TranslateTransition(Duration.millis(320), n);
        t.setToY(0);
        t.setInterpolator(SALIDA_SUAVE);
        new ParallelTransition(f, t).play();
    }

    /** Un campo o mensaje que aparece: más corto que la entrada de una pantalla. */
    public static void aparecer(Node n) {
        if (n == null) return;
        n.setOpacity(0);
        n.setTranslateY(-6);
        FadeTransition f = new FadeTransition(Duration.millis(200), n);
        f.setToValue(1);
        TranslateTransition t = new TranslateTransition(Duration.millis(200), n);
        t.setToY(0);
        t.setInterpolator(SALIDA_SUAVE);
        new ParallelTransition(f, t).play();
    }

    /** Sacudida corta de "algo salió mal" (3 vaivenes de 8 px). */
    public static void sacudir(Node n) {
        if (n == null) return;
        TranslateTransition t = new TranslateTransition(Duration.millis(55), n);
        t.setFromX(0);
        t.setByX(8);
        t.setCycleCount(6);
        t.setAutoReverse(true);
        t.setOnFinished(e -> n.setTranslateX(0));
        t.play();
    }

    /**
     * Aviso flotante abajo al centro que se va solo a los 5 s (como los "toast" de la web).
     * No es una ventana de diálogo: no hay que cerrarlo ni bloquea la pantalla.
     */
    public static void aviso(Stage stage, String texto) {
        if (stage == null || stage.getScene() == null) return;
        Label etiqueta = new Label(texto);
        etiqueta.setWrapText(true);
        etiqueta.setMaxWidth(520);
        etiqueta.getStyleClass().add("aviso-flotante");
        etiqueta.getStylesheets().setAll(stage.getScene().getStylesheets());
        Popup popup = new Popup();
        popup.getContent().add(etiqueta);
        popup.setAutoFix(true);
        popup.show(stage);
        // Se coloca abajo al centro, ya que se conoce su tamaño.
        popup.setX(stage.getX() + (stage.getWidth() - etiqueta.getWidth()) / 2);
        popup.setY(stage.getY() + stage.getHeight() - etiqueta.getHeight() - 48);
        etiqueta.setOpacity(0);
        FadeTransition entra = new FadeTransition(Duration.millis(220), etiqueta);
        entra.setToValue(1);
        FadeTransition sale = new FadeTransition(Duration.millis(400), etiqueta);
        sale.setToValue(0);
        SequentialTransition s = new SequentialTransition(entra, new PauseTransition(Duration.seconds(5)), sale);
        s.setOnFinished(e -> popup.hide());
        s.play();
    }
}
