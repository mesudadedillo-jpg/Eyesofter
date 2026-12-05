# Eyesofter
Desktop aplication

## Cómo ejecutarlo

1. `INSTALAR_REQUISITOS.bat` (se abre como administrador: instala Java 21, Maven y los modelos de voz, y compila).
2. `INICIAR_EYESOFTER.bat`.

Detalles en [EJECUTAR_EYESOFTER.md](EJECUTAR_EYESOFTER.md).

## Conexión con EYESOFTER Suite (C-RFN-02, C-RFNN-03)

Cada tamizaje terminado se envía al servidor de la Suite para que Enfermería le dé seguimiento en el
portal y el tutor reciba el aviso en la app.

Instalar el escritorio y entrar con la cuenta local (`root`) **no da acceso a ningún dato de la escuela**.
Cada computadora debe **conectarse a la escuela** con la cuenta del portal de alguien de Dirección o Enfermería.

**Lo normal (automático):** entra al escritorio con tu **correo y contraseña del portal** (o *Iniciar sesión
con Google*). Si el equipo todavía no está conectado, se conecta solo a las escuelas de esa cuenta y avisa
"Equipo conectado a la escuela". No hay que abrir el navegador ni escribir códigos.

No funciona con el administrador global (no tiene una escuela fija) ni con cuentas sin escuela asignada:
en el portal, *Usuarios → Editar*, asigna la escuela a la cuenta de Enfermería.

**Manual** (**Configuración → Conexión con EYESOFTER Suite**). La tarjeta muestra tres pasos con ✓ / ✗
(servidor, sesión, equipo conectado) y estos botones, cada uno con su explicación al pasar el mouse:

| Botón | Qué hace |
|---|---|
| Comprobar conexión | Revisa que el servidor responda y que el equipo siga conectado |
| Conectar con mi cuenta | Conecta el equipo con la cuenta con la que entraste (solo si entraste con una cuenta del portal) |
| Conectar con otra cuenta… | Abre el navegador con un código (p. ej. `K7QM-3RTA`): inicia sesión con la cuenta del portal que autoriza, confirma que el código coincide y autoriza |
| Reenviar pendientes ahora | Manda ya lo que quedó en la cola sin esperar el siguiente reintento |
| Desconectar este equipo | Quita el acceso de esta computadora a los datos de la escuela |

Ya conectado, el escritorio envía lo pendiente.

### Registrar a un alumno: CURP obligatoria, tutor opcional

Son las mismas reglas que en el portal y en la app:

- **CURP obligatoria** y con formato válido. Al escribirla se llena sola la fecha de nacimiento, y si se escribe
  otra fecha debe coincidir con la CURP.
- **El tutor es opcional.** Si aún no se sabe quién es, basta CURP, nombre completo y grado/grupo: se continúa
  y el tutor se asigna después (aquí mismo o en el portal, en la ficha del alumno → *Asignar tutor*).
  La CURP del tutor también es opcional.
- **El teléfono y el correo de contacto son los del tutor** (a un menor no se le piden). El teléfono, de 10 dígitos.
- **No hace falta darlo de alta antes en el portal ni capturar su matrícula.** Al enviar el resultado, el
  escritorio registra al alumno en el portal por su CURP (`POST /api/escritorio/alumnos`) y el portal le
  genera la matrícula. Si ya existía, no se cambia nada de lo que capturó la escuela: solo se completa la
  CURP y, si no tenía tutor, se le asigna el capturado aquí.

También se puede buscar con *Buscar matrícula en el portal* (mínimo 3 letras, por nombre, matrícula o CURP).

### Trabajar en la escuela: jornada por grupo

En **Registro de paciente → Jornada por grupo (lista del portal)** se elige un grupo de la escuela (se ve cuántos
ya se evaluaron en el ciclo) y luego al alumno que va a pasar. El registro se llena solo con lo que ya está en la
Suite: nombre, fecha de nacimiento, grado y grupo, matrícula y los datos del tutor; no hay que volver a capturarlos.
La lista marca a quién ya se evaluó hoy en ese equipo, a quién usa lentes y a quién tiene un **caso pendiente de
atención con el especialista**, para recordárselo a la familia: el resultado nuevo se agrega a su caso.
Al terminar una prueba y volver al registro, la lista del mismo grupo se abre sola para seguir con el siguiente.
*Buscar matrícula en el portal* también llena todo el registro al elegir al alumno.

Si el portal aún no tiene la CURP de un alumno (dado de alta antes de esta regla), el registro pide escribirla
y, al enviar, el portal la completa.

Para retirar el acceso a un equipo: pulsa **Desconectar este equipo** en esa computadora, o cambia la contraseña / desactiva en el
portal la cuenta que lo autorizó (eso lo desvincula al instante desde el servidor).

Si no hay internet, los envíos quedan en una cola local y se reintentan solos (30 s, 1 min, 2 min… hasta
30 min). Si la falla dura más de 30 minutos, Enfermería recibe una alerta. La tabla *Envíos al portal*
muestra lo enviado, lo pendiente y lo que necesita corrección (por ejemplo, una matrícula que no existe).

### Portal en vivo (datos en tiempo real de la cuenta)

Al entrar al escritorio con una **cuenta del portal** (correo, o *Iniciar sesión con Google*), el menú
**Portal en vivo** muestra lo mismo que esa cuenta ve en la web y en la app, solo de sus escuelas, y se
actualiza cada 5 segundos mientras está en pantalla (C-RC-02):

| Pestaña | Ruta del servidor | Qué muestra |
|---|---|---|
| Avisos | `GET /api/notificaciones` | La bandeja de la cuenta (alertas de Enfermería, avisos…). Doble clic = leído también en la web y la app |
| Tamizajes | `GET /api/tamizajes` | Los más recientes de sus escuelas, enviados por este o por otro equipo, con semáforo en color y texto |
| Seguimiento de tutores | `GET /api/notificaciones/seguimiento` | Qué familias ya abrieron su resultado y por dónde les llegó |
| Comprobantes | `GET /api/comprobantes?estado=PENDIENTE` | Recetas y comprobantes que subieron los tutores desde la app |
| Grupos y alumnos | `GET /api/escritorio/grupos` y `/grupo` | Los grupos de la escuela con cuántos alumnos y evaluados; al elegir uno, sus alumnos (usa el token del equipo) |

Usa el token de la **sesión** (no el del equipo), que solo vive en memoria y dura 12 h para el personal escolar.
Si vence o la cuenta cambia en el portal, la sección lo indica y basta con cerrar sesión y volver a entrar.
Si se entró **sin internet** (respaldo local), la sección avisa que no hay datos en línea.

## Grupos escolares y pasar de año

En **Panel de control → Grupos** se registra cada grupo (nivel, grado, letra, ciclo escolar y docente) y se
inscriben sus pacientes (*Inscribir pacientes*, o al dar de alta / editar un paciente). El grado de un paciente con
grupo lo pone el grupo: `3° B - Primaria`, el mismo formato del portal, así que un alumno que llega de la *jornada
por grupo* se inscribe solo si ya existe ese grupo en el equipo.

Al cerrar el ciclo escolar:
- **Pasar de año** (un grupo) o **Pasar de año a todos** (se confirma escribiendo `PASAR DE AÑO`): cada grupo sube
  un grado con todos sus pacientes y avanza el ciclo. Se procesa del grado más alto al más bajo y es todo o nada.
- 3° de preescolar, 6° de primaria y 3° de secundaria **egresan**: el grupo se cierra (pestaña *Egresados*) y sus
  pacientes quedan marcados como egresados, con su historial completo.
- Un grupo no puede pasar de año dos veces en menos de 180 días (evita repetirlo por error); para corregir un
  grado, edite el grupo.

## Seguridad de las cuentas locales

Las contraseñas se guardan con hash PBKDF2 (nunca en texto plano), 3 intentos fallidos bloquean la cuenta
15 minutos, y la contraseña inicial `root` debe cambiarse en el primer acceso.

## Exactitud clínica: equipo, distancia y edad

El resultado depende del equipo y de la persona; la aplicación se ajusta a ambos y
guarda en cada expediente (base local y PDF) las condiciones en que se midió.

**Pantalla**
- El tamaño real se mide una vez por equipo con una tarjeta bancaria o credencial
  (Configuración → *Medir con tarjeta*). La medición queda ligada a esa pantalla: si
  la prueba se muestra en otra, se avisa.
- Una fila cuyo optotipo mediría menos de 5 píxeles físicos no se muestra (ya no
  tendría su forma). Si la persona lee la fila más pequeña posible, el resultado se
  marca "en el límite de la pantalla"; si la pantalla no alcanza la línea de
  referencia para la edad, el tamizaje sale **no concluyente** y la pantalla de
  configuración indica a qué distancia hay que alejarse.
- Si la fila 20/200 no cabe en la ventana (distancias largas en laptops), la prueba
  empieza en la primera fila que cabe y da por leídas las de arriba (criterio ETDRS).
- La altura de las letras se mide sobre la tipografía que realmente se dibuja (si
  Arial no está instalada, la sustituta tiene otra altura).

**Distancia (cámara)**
- Se ubican los ojos con YuNet (`modelo_opencv/face_detection_yunet_2023mar.onnx`,
  licencia MIT, OpenCV 4.9; corre en cualquier CPU) y se usa la distancia entre
  pupilas (DP) del paciente: medida con cinta en la sesión, capturada por la clínica
  o estimada por la edad. Antes se suponía la misma DP para todos y a los niños se
  les pedía acercarse de más (su agudeza salía mejor de lo real).
- Calibración: con la persona a una distancia medida con cinta, *Calibrar a esta
  distancia*. Sin cinta: 4 hojas tamaño carta a lo largo miden 1.12 m. Con la cámara
  ya calibrada, la misma acción mide la DP real del paciente.
- La tolerancia de distancia es la configurada, pero nunca más del 10 % de la
  distancia objetivo.

**Edad**
- Se toma de la fecha de nacimiento o, si falta, de la CURP.
- Menores de 6 años: se sugiere la **E direccional** (4 por fila, se pasa con 3/4,
  puntuación por fila completa para controlar el azar). Se responde señalando
  (flechas del teclado en modo asistido) o diciendo arriba/abajo/izquierda/derecha.
- Línea aprobatoria por edad (AAPOS/AAP 2016, ajustable en `ResultadoClinico`):
  3 años 20/50, 4 años 20/40, 5–17 años 20/32; adultos, 20/40. Menores de 3 años:
  aviso de que los optotipos no son confiables (fotocribado o valoración pediátrica).

**Otras condiciones que se registran**: si usa lentes y si los traía, brillo al
máximo sin reflejos y sin "Luz nocturna", optotipo usado y método de captura (voz
o manual; en menores de 8 años se recomienda el modo asistido).

**Contraste y Amsler**: el contraste se puntúa con el gris que realmente se dibuja
(con 8 bits los niveles más finos se repetían) y siempre con letras de 2.8°; la
rejilla de Amsler indica la distancia exacta (29 cm, o menos si la pantalla obliga a
reducirla).
## Datos clínicos: nunca en el repositorio ni en el instalador

`eyesofter_local.db`, `citas_agenda.json`, `eyesofter_export.sql`, `eyesofter_config.properties` y `.env` están en
`.gitignore` y `EMPAQUETAR_EYESOFTER.ps1` ya **no** los copia a `release\EYESOFTER`. Cada instalación empieza vacía.
