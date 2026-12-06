package com.eyesofter.ui;

import com.eyesofter.db.GestorBaseDatos;
import com.eyesofter.registro.Curp;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;

import java.time.LocalDate;

/**
 * Controlador de registro de paciente y persona responsable.
 * Conectado a Registro.fxml
 */
public class ControladorRegistro {

    private Stage stagePrincipal;

    // --- ELEMENTOS DEL AVENTURERO INYECTADOS DESDE FXML ---
    @FXML private ComboBox<String> cmbPacientesExistentes;
    @FXML private TextField txtCurpAlumno;
    @FXML private TextField txtNombreAlumno;
    @FXML private TextField txtEdad;
    @FXML private DatePicker dpFechaNacimiento;
    @FXML private TextField txtGradoGrupo;

    // --- ELEMENTOS DEL GUARDIÁN INYECTADOS DESDE FXML ---
    @FXML private ComboBox<String> cmbTutoresExistentes;
    @FXML private TextField txtCurpTutor;
    @FXML private TextField txtNombreTutor;
    @FXML private TextField txtTelefonoTutor;
    @FXML private TextField txtCorreoTutor;

    @FXML private Button btnContinuar;
    @FXML private TextField txtMatricula;
    @FXML private javafx.scene.control.CheckBox chkConsentimiento;
    @FXML private ComboBox<SesionEvaluacion.ModoEvaluacion> cmbModoEvaluacion;
    @FXML private Label lblSeguimientoPortal;

    public static void mostrarVentana(Stage stage) {

        GestorBaseDatos.inicializarBaseDatos();

        try {
            FXMLLoader loader = new FXMLLoader(ControladorRegistro.class.getResource("/fxml/Registro.fxml"));
            Parent root = loader.load();

            ControladorRegistro controlador = loader.getController();
            controlador.inicializar(stage);

            stage.setTitle("EYESOFTER · Registro de paciente");
            stage.setScene(new Scene(PantallaAdaptable.envolver(root, true)));

            ModoKiosco.aplicar(stage);

            stage.show();
        } catch (Exception e) {
            System.err.println("⚠️ Error al cargar Registro.fxml. Verifica la ruta en resources.");
            e.printStackTrace();
        }
    }

    /**
     * Inicializa los ComboBox y sus eventos de autocompletado
     */
    private void inicializar(Stage stage) {
        this.stagePrincipal = stage;

        cargarPacientes(cmbPacientesExistentes);
        cargarTutores(cmbTutoresExistentes);
        cmbModoEvaluacion.setItems(FXCollections.observableArrayList(SesionEvaluacion.ModoEvaluacion.values()));
        cmbModoEvaluacion.setValue(SesionEvaluacion.ModoEvaluacion.ASISTIDA);
        cmbPacientesExistentes.setEditable(true);
        cmbTutoresExistentes.setEditable(true);
        txtEdad.textProperty().addListener((obs, anterior, edad) -> actualizarEstadoResponsable());
        // La CURP trae la fecha de nacimiento: se llena sola (y con ella la edad).
        txtCurpAlumno.textProperty().addListener((obs, anterior, curp) -> {
            LocalDate f = Curp.fechaNacimiento(curp);
            if (f != null && !f.equals(dpFechaNacimiento.getValue())) { dpFechaNacimiento.setValue(f); actualizarEdadDesdeFecha(); }
        });

        // Acción: Autocompletar datos del Alumno al seleccionar
        cmbPacientesExistentes.setOnAction(e -> {
            String seleccion = cmbPacientesExistentes.getValue();
            if (seleccion != null && seleccion.contains(" | ")) {
                String[] datos = seleccion.split(" \\| ");
                if (datos.length >= 4) {
                    txtCurpAlumno.setText(datos[0]); // CURP
                    txtNombreAlumno.setText(datos[1]); // Nombre

                    try {
                        dpFechaNacimiento.setValue(LocalDate.parse(datos[2]));
                    } catch (Exception ex) {
                        dpFechaNacimiento.setValue(null);
                    }

                    txtGradoGrupo.setText(datos[3]); // Grado y Grupo
                    txtMatricula.setText(com.eyesofter.sincronizacion.ColaSincronizacion.obtenerMatricula(datos[0]));
                    actualizarEdadDesdeFecha();
                }
            }
        });

        // Acción: Autocompletar datos del Tutor al seleccionar
        cmbTutoresExistentes.setOnAction(e -> {
            String seleccion = cmbTutoresExistentes.getValue();
            if (seleccion != null && seleccion.contains(" | ")) {
                String[] datos = seleccion.split(" \\| ");
                if (datos.length >= 4) {
                    txtCurpTutor.setText(datos[0]);
                    txtNombreTutor.setText(datos[1]);
                    txtTelefonoTutor.setText(datos[2]);
                    txtCorreoTutor.setText(datos[3]);
                }
            }
        });

        // Jornada escolar en curso: al volver al registro se ofrece de inmediato al siguiente alumno del grupo.
        if (DialogoJornadaGrupo.hayJornadaEnCurso()) javafx.application.Platform.runLater(this::elegirDelGrupo);
    }

    /** Jornada en la escuela: elegir al alumno de la lista de su grupo y llenar todo el registro. */
    @FXML private void elegirDelGrupo() {
        DialogoJornadaGrupo.elegir(stagePrincipal).ifPresent(this::llenarDesdePortal);
    }

    /**
     * Llena el registro con lo que ya está en la Suite (alumno y tutor) para no capturarlo dos
     * veces. Si el portal ya tiene su CURP se usa; si no (alumnos dados de alta antes), se usa la
     * que se haya escrito aquí o, como último recurso, la matrícula como folio.
     */
    private void llenarDesdePortal(com.eyesofter.sincronizacion.ClienteSuite.AlumnoPortal a) {
        String folio = txtCurpAlumno.getText().trim();
        if (a.curp() != null && !a.curp().isBlank()) {
            txtCurpAlumno.setText(a.curp());
        } else if (folio.isEmpty()) {
            // El portal aún no tiene su CURP: se usa la de un registro anterior de este equipo, si hay;
            // si no, el campo queda vacío para escribirla (al enviar, el portal la completa).
            GestorBaseDatos.PacienteInfo previo = buscarPorMatricula(a.matricula());
            if (previo != null) txtCurpAlumno.setText(previo.curp);
        }
        txtMatricula.setText(a.matricula());
        txtNombreAlumno.setText(a.nombreCompleto());
        txtGradoGrupo.setText(a.gradoGrupo());
        try { dpFechaNacimiento.setValue(a.fechaNacimiento().isBlank() ? null : LocalDate.parse(a.fechaNacimiento().substring(0, 10))); }
        catch (Exception ex) { dpFechaNacimiento.setValue(null); }
        actualizarEdadDesdeFecha();
        if (!a.tutorNombre().isBlank() && !esMayorEdad()) {
            if (txtCurpTutor.getText().isBlank()) txtCurpTutor.setText("PORTAL-" + a.matricula());
            txtNombreTutor.setText(a.tutorNombre());
            txtTelefonoTutor.setText(a.tutorTelefono());
            txtCorreoTutor.setText(a.tutorCorreo());
        }
        StringBuilder aviso = new StringBuilder("Datos tomados del portal. ");
        if (txtCurpAlumno.getText().isBlank()) aviso.append("El portal aún no tiene su CURP: escríbala. ");
        if (a.tutorNombre().isBlank()) aviso.append("Aún no tiene tutor asignado: puede capturarlo abajo o continuar sin él. ");
        aviso.append(a.estadoSeguimiento()).append('.');
        if (a.usaLentes()) aviso.append(" Usa lentes: que haga la prueba con ellos puestos.");
        if (!a.accesoAppTexto().isBlank()) aviso.append(" Entra a la app: ").append(a.accesoAppTexto().toLowerCase()).append('.');
        if (a.pendienteEspecialista()) aviso.append(" Recuerde a la familia acudir con el especialista; el resultado de hoy se agrega a su caso.");
        lblSeguimientoPortal.setText(aviso.toString());
        lblSeguimientoPortal.setVisible(true);
        lblSeguimientoPortal.setManaged(true);
    }

    private static GestorBaseDatos.PacienteInfo buscarPorMatricula(String matricula) {
        for (GestorBaseDatos.PacienteInfo p : GestorBaseDatos.obtenerPacientes("")) {
            if (matricula.equalsIgnoreCase(com.eyesofter.sincronizacion.ColaSincronizacion.obtenerMatricula(p.curp))) return p;
        }
        return null;
    }

    /**
     * Acción conectada al botón de guardar y configurar la sesión.
     */
    @FXML
    private void guardarYContinuar() {
        String curpA = Curp.normalizar(txtCurpAlumno.getText());
        String nombreA = txtNombreAlumno.getText().trim();
        String gradoA = txtGradoGrupo.getText().trim();
        String fechaNacA = (dpFechaNacimiento.getValue() != null) ? dpFechaNacimiento.getValue().toString() : "";

        String curpT = txtCurpTutor.getText().trim();
        String nombreT = txtNombreTutor.getText().trim();
        String telT = txtTelefonoTutor.getText().trim();
        String correoT = txtCorreoTutor.getText().trim();
        SesionEvaluacion.ModoEvaluacion modo = cmbModoEvaluacion.getValue();

        if (!esMayorEdad() && !chkConsentimiento.isSelected()) {
            showAlert("Falta el consentimiento", "Para evaluar a un menor de edad, la persona responsable debe conocer el aviso de privacidad y autorizar el tratamiento de sus datos (C-RC-08).");
            return;
        }
        String problema = validar(curpA, nombreA, dpFechaNacimiento.getValue(), txtEdad.getText(), nombreT, telT,
                GestorBaseDatos.buscarPacientePorCurp(curpA) != null);
        if (problema != null) {
            showAlert("Revise los datos", problema);
            return;
        }
        if (fechaNacA.isEmpty() && Curp.fechaNacimiento(curpA) != null) fechaNacA = Curp.fechaNacimiento(curpA).toString();
        // Tutor opcional: sin nombre se continúa sin tutor y se asigna después. Su CURP también es
        // opcional: si no se sabe, se usa una llave local.
        boolean conTutor = !esMayorEdad() && !nombreT.isEmpty();
        if (conTutor && curpT.isEmpty()) curpT = GestorBaseDatos.llaveTutorLocal(curpA, telT);
        if (!conTutor) curpT = "";

        try {
            if (conTutor) GestorBaseDatos.registrarTutor(curpT, nombreT, telT, correoT);
            GestorBaseDatos.registrarPaciente(curpA, nombreA, fechaNacA, gradoA, curpT);
            com.eyesofter.sincronizacion.ColaSincronizacion.guardarMatricula(curpA, txtMatricula.getText());
            DialogoJornadaGrupo.marcarEvaluado(txtMatricula.getText());

            SesionEvaluacion.iniciar(curpA, nombreA, gradoA, fechaNacA);
            // Sin fecha ni CURP válida: se usa la edad escrita a mano (afecta optotipo, DP y criterios).
            if (!Double.isFinite(SesionEvaluacion.getEdadAnios())) {
                try { SesionEvaluacion.registrarEdadCapturada(Double.parseDouble(txtEdad.getText().trim())); } catch (Exception ignored) { }
            }
            SesionEvaluacion.configurarModo(modo);
            System.out.println("[DB EXITOSA]: paciente y responsable registrados.");

            ControladorConfiguracion.mostrarVentana(stagePrincipal, curpA, nombreA, gradoA);

        } catch (Exception ex) {
            showAlert("Error de Base de Datos", "Ocurrió un error al guardar: " + ex.getMessage());
            ex.printStackTrace();
        }
    }

    /**
     * Mismas reglas que el portal: CURP obligatoria y con formato válido (salvo registros anteriores
     * de este equipo guardados con folio), la fecha debe coincidir con la CURP, nombre obligatorio y el
     * tutor opcional; si se escribe su teléfono, de 10 dígitos. null = todo bien.
     */
    static String validar(String curp, String nombre, LocalDate fecha, String edad, String nombreTutor, String telefonoTutor, boolean yaRegistrado) {
        if (curp == null || curp.isBlank()) return "La CURP del estudiante es obligatoria.";
        if (!Curp.esValida(curp) && !yaRegistrado) return Curp.MENSAJE_FORMATO;
        LocalDate deCurp = Curp.fechaNacimiento(curp);
        if (deCurp != null && fecha != null && !deCurp.equals(fecha))
            return "La fecha de nacimiento no coincide con la CURP (la CURP dice " + deCurp.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ").";
        if (nombre == null || nombre.isBlank()) return "Escriba el nombre completo del estudiante.";
        String problemaEdad = validarEdad(edad, fecha != null ? fecha : deCurp, LocalDate.now());
        if (problemaEdad != null) return problemaEdad;
        String tel = telefonoTutor == null ? "" : telefonoTutor.replaceAll("\\D", "");
        if (!tel.isEmpty() && tel.length() != 10) return "El teléfono de contacto (del tutor) debe tener 10 dígitos.";
        if (!tel.isEmpty() && (nombreTutor == null || nombreTutor.isBlank())) return "Escriba el nombre del tutor dueño de ese teléfono, o deje vacío el teléfono.";
        return null;
    }

    /**
     * La edad se pide siempre junto con la CURP (mismas reglas que el portal, la app y el servidor):
     * obligatoria, en años cumplidos y, si se conoce la fecha de nacimiento, debe coincidir con ella.
     */
    static String validarEdad(String edad, LocalDate nacimiento, LocalDate hoy) {
        if (edad == null || edad.isBlank()) return "Escriba la edad del estudiante (en años).";
        int anios;
        try { anios = Integer.parseInt(edad.trim()); } catch (NumberFormatException e) { return "La edad debe ser un número entero de años."; }
        if (anios < 0 || anios > 120) return "La edad debe estar entre 0 y 120 años.";
        if (nacimiento != null) {
            int real = java.time.Period.between(nacimiento, hoy).getYears();
            if (real != anios) return "La edad no coincide con la fecha de nacimiento de la CURP: debe ser " + real + " años.";
        }
        return null;
    }

    /** Busca al alumno en el portal para tomar su matrícula sin capturarla a mano. */
    @FXML private void buscarMatricula() {
        String curp = txtCurpAlumno.getText().trim();
        DialogoMatricula.elegir(stagePrincipal, curp, txtNombreAlumno.getText()).ifPresent(e -> {
            if (e.alumno != null) llenarDesdePortal(e.alumno); else txtMatricula.setText(e.matricula);
        });
    }

    @FXML private void buscarPorCurp() {
        GestorBaseDatos.PacienteInfo paciente = GestorBaseDatos.buscarPacientePorCurp(txtCurpAlumno.getText());
        if (paciente == null) { showAlert("Sin coincidencias", "No se encontró un registro con esa CURP o folio."); return; }
        txtCurpAlumno.setText(paciente.curp); txtNombreAlumno.setText(paciente.nombre); txtGradoGrupo.setText(paciente.gradoGrupo);
        txtMatricula.setText(com.eyesofter.sincronizacion.ColaSincronizacion.obtenerMatricula(paciente.curp));
        try { dpFechaNacimiento.setValue(paciente.fechaNacimiento == null || paciente.fechaNacimiento.isBlank() ? null : LocalDate.parse(paciente.fechaNacimiento)); } catch (Exception ignored) { }
        txtCurpTutor.setText(paciente.curpTutor == null ? "" : paciente.curpTutor); txtNombreTutor.setText(paciente.nombreTutor == null ? "" : paciente.nombreTutor);
        txtTelefonoTutor.setText(paciente.telefonoTutor == null ? "" : paciente.telefonoTutor); txtCorreoTutor.setText(paciente.correoTutor == null ? "" : paciente.correoTutor);
        actualizarEdadDesdeFecha();
    }

    private void actualizarEdadDesdeFecha() {
        if (dpFechaNacimiento.getValue() == null) return;
        txtEdad.setText(String.valueOf(java.time.Period.between(dpFechaNacimiento.getValue(), LocalDate.now()).getYears()));
    }

    private boolean esMayorEdad() {
        try { return Integer.parseInt(txtEdad.getText().trim()) >= 18; } catch (Exception e) { return false; }
    }

    private void actualizarEstadoResponsable() {
        boolean deshabilitar = esMayorEdad();
        cmbTutoresExistentes.setDisable(deshabilitar); txtCurpTutor.setDisable(deshabilitar); txtNombreTutor.setDisable(deshabilitar);
        txtTelefonoTutor.setDisable(deshabilitar); txtCorreoTutor.setDisable(deshabilitar);
        if (deshabilitar) { txtCurpTutor.clear(); txtNombreTutor.clear(); txtTelefonoTutor.clear(); txtCorreoTutor.clear(); }
    }

    @FXML private void cancelar() { Navegador.mostrar(stagePrincipal, "/fxml/PanelAdministrativo.fxml", "EYESOFTER · Panel de control"); }

    // --- MÉTODOS PARA CARGAR DATOS ---
    private void cargarPacientes(ComboBox<String> comboBox) {
        ObservableList<String> listaPacientes = FXCollections.observableArrayList();
        for (GestorBaseDatos.PacienteInfo paciente : GestorBaseDatos.obtenerPacientes("")) {
            listaPacientes.add(paciente.curp + " | " + paciente.nombre + " | " +
                    (paciente.fechaNacimiento == null ? "" : paciente.fechaNacimiento) + " | " +
                    (paciente.gradoGrupo == null ? "" : paciente.gradoGrupo));
        }
        comboBox.setItems(listaPacientes);
    }

    private void cargarTutores(ComboBox<String> comboBox) {
        ObservableList<String> listaTutores = FXCollections.observableArrayList();

        for (GestorBaseDatos.PacienteInfo tutor : GestorBaseDatos.obtenerTutores()) {
            listaTutores.add(tutor.curp + " | " + tutor.nombreTutor + " | " +
                    (tutor.telefonoTutor == null ? "" : tutor.telefonoTutor) + " | " +
                    (tutor.correoTutor == null ? "" : tutor.correoTutor));
        }
        comboBox.setItems(listaTutores);
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
