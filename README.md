# A Simple Island

*Sí, otra Dynamic Island, pero esta incorpora componentes en Rust y está pensada para ser ligera.*

A Simple Island es una aplicación para Android inspirada en Dynamic Island. Ofrece una isla interactiva y personalizable para controlar tu música, consultar lo que se está reproduciendo y acceder a funciones útiles desde una interfaz compacta.

Está desarrollada buscando un equilibrio entre fluidez, funcionalidad y consumo de recursos.

---

## Características principales

- **Isla clásica:** interfaz flotante sobre otras aplicaciones.
- **Modo experimental:** isla negra integrada alrededor del recorte de cámara, cuando el dispositivo lo permite.
- **Controles multimedia:** reproducir, pausar, cambiar de canción y controlar el progreso.
- **Reproductor local:** reproduce música almacenada en tu dispositivo.
- **Integración multimedia:** compatibilidad con reproductores externos mediante las sesiones multimedia de Android.
- **Información de reproducción:** carátulas, títulos y metadatos cuando están disponibles.
- **Detección de reproductores:** identificación de aplicaciones multimedia compatibles.
- **Personalización:** temas Claro, Oscuro y AMOLED, además de fondos personalizados.
- **Idiomas:** interfaz disponible en español e inglés.
- **Exclusiones de aplicaciones:** permite seleccionar aplicaciones sobre las que no deseas mostrar la isla.
- **Detección automática de juegos:** intenta ocultar la isla durante el uso de juegos y restaurarla al salir. Esta función todavía presenta problemas de fiabilidad.

La compatibilidad y el comportamiento de algunas funciones dependen del dispositivo, la versión de Android y las modificaciones del fabricante.

## Funciona sin internet

Una parte importante de A Simple Island funciona localmente y no requiere conexión a internet.

### Funciones disponibles sin conexión

- Reproducir música almacenada en el dispositivo.
- Mostrar y utilizar la isla interactiva.
- Cambiar temas y personalizar su apariencia.
- Guardar y utilizar configuraciones locales.
- Consultar y controlar sesiones multimedia compatibles del dispositivo.
- Detectar aplicaciones instaladas mediante la información proporcionada por Android.

### Funciones que pueden necesitar internet

Los servicios de música en streaming, como Spotify o YouTube Music, dependen de la conexión y de los requisitos del propio servicio.

**A Simple Island no necesita un servidor en la nube para sus funciones principales.**

Que un reproductor externo pueda controlarse desde la isla no significa que su servicio de música funcione sin internet.

## Tecnologías utilizadas

A Simple Island combina Kotlin y Rust para implementar diferentes partes de la aplicación.

### Kotlin

Se utiliza para la integración principal con Android:

- Interfaz y lógica de la aplicación.
- Gestión de permisos y ciclo de vida.
- Sesiones multimedia y controles de reproducción.
- Superposición flotante.
- Integración con las APIs del sistema.

### Rust

Se utiliza en módulos nativos específicos, integrados con Kotlin mediante JNI, para implementar lógica de bajo nivel donde resulta conveniente.

Rust aporta seguridad de memoria y permite separar determinados componentes nativos de la lógica principal de Android.

No toda la aplicación está escrita en Rust ni su utilización hace automáticamente más rápida toda la aplicación. Cada tecnología se utiliza donde tiene sentido dentro de la arquitectura.

## Permisos

A Simple Island utiliza permisos de Android para proporcionar determinadas funciones.

| Permiso | Para qué se utiliza |
|---|---|
| Mostrar sobre otras aplicaciones | Mostrar la isla flotante. |
| Acceso a notificaciones y sesiones multimedia | Integrar controles de reproductores compatibles. |
| Acceso de uso | Identificar aplicaciones en primer plano para las funciones de detección. |
| Acceso a música y archivos de audio | Leer y reproducir música local. |
| Notificaciones | Funciones del servicio multimedia cuando Android las requiere. |

Algunos permisos deben concederse manualmente desde los ajustes del dispositivo.

La disponibilidad y el comportamiento de estos permisos pueden variar según la versión de Android y el fabricante.

## Instalación

1. Entra en la sección [Releases](https://github.com/AsisOff/A-Simple-Island/releases).
2. Descarga el APK de la versión que quieras instalar.
3. Abre el archivo desde tu dispositivo Android.
4. Si Android lo solicita, autoriza la instalación desde esa fuente.
5. Instala y abre A Simple Island.
6. Concede únicamente los permisos necesarios para las funciones que quieras utilizar.
7. Configura el estilo de isla y personaliza su apariencia.

**Seguridad:** si Android o Google Play Protect muestra una advertencia, no desactives la protección del dispositivo. Comprueba que descargaste el APK desde las Releases oficiales y verifica su SHA-256 antes de instalarlo.

### Actualizar una versión anterior

- Descarga el APK de la nueva versión.
- Instálalo sobre la versión anterior, sin desinstalarla.
- Si se mantiene el mismo identificador de aplicación y la misma firma, tus datos y preferencias deberían conservarse.

**No desinstales la aplicación si deseas conservar tu configuración.**

## Información técnica

| Propiedad | Valor |
|---|---|
| Nombre | A Simple Island |
| Application ID | `com.aspil` |
| Plataforma | Android |
| Android mínimo | Android 8.0 (API 26) |
| Tecnologías | Kotlin + Rust |
| Estado | Beta |
| Distribución | APK |
| Código fuente | Público |
| Licencia | Sin licencia (todos los derechos reservados) |

El repositorio es público para consultar el código. No se ha concedido una licencia de código abierto ni permisos generales para reutilizarlo, modificarlo o redistribuirlo.

Los cambios de cada versión, las nuevas funciones y los requisitos de permisos se documentarán en las notas de la versión correspondiente, evitando llenar la aplicación de información innecesaria.

## Limitaciones conocidas

A Simple Island todavía está en desarrollo.

- La detección automática de juegos continúa siendo poco fiable y requiere mejoras.
- La isla experimental puede presentar diferencias de comportamiento dependiendo del recorte de cámara.
- Las funciones de superposición pueden variar entre fabricantes, especialmente en sistemas como OriginOS, One UI y HyperOS.
- La integración con reproductores externos depende de que estos proporcionen sesiones multimedia compatibles.
- Algunas funciones necesitan permisos específicos para funcionar correctamente.

Los comentarios y reportes de errores reproducibles son bienvenidos.

---

## Una nota del creador

A Simple Island es un proyecto que desarrollé pensando tanto en dispositivos de recursos limitados como en equipos más potentes.

La idea es ofrecer una experiencia fluida y cómoda sin exigir demasiados recursos ni sacrificar innecesariamente la memoria RAM.

Espero que cualquiera que decida probarla la disfrute. ¡Y solo puedo decir una cosa: jueguen con ella!

Estoy abierto a comentarios, sugerencias, optimizaciones y reportes de errores. Cualquier aporte será bien recibido.

**Contacto:** aspiOFF@proton.me

**— Aspii, creador de A Simple Island.**
