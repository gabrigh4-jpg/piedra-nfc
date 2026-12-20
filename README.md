# Piedra NFC

App de Android para bloquear y desbloquear apps con pegatinas NFC.

- Registras cada pegatina dentro de la app: la acercas, le pones nombre, eliges qué hace (solo bloquear, solo desbloquear o alternar) y qué apps afecta.
- Al pasar el móvil por una pegatina, Android abre la app sola, aplica la acción y vibra. No hace falta abrir nada antes.
- Las apps bloqueadas quedan tapadas por una pantalla de bloqueo hasta que pases la pegatina de desbloqueo.
- Con apps bloqueadas, no se puede cambiar la configuración. Si pierdes la pegatina, existe un desbloqueo de emergencia que tarda 10 minutos.
- Bloquea también **webs** en cualquier navegador (por dominio: `youtube.com` incluye enlaces a vídeos y la versión móvil). Usa una VPN local que solo filtra nombres (DNS); no envía nada fuera del móvil.
- Todo se guarda en el móvil. No hay cuentas, anuncios ni conexión a internet.

## Instalar o actualizar

1. Abre **Releases** en este repositorio (desde el móvil) y descarga el último `PiedraNFC-v1.X.apk`.
2. Ábrelo. Si Android lo pide, permite instalar apps desde el navegador.
3. Al actualizar, instala el APK nuevo encima del anterior: las pegatinas y la configuración se conservan.

## Primera configuración

1. Abre la app y dale los permisos que te pide (cada uno tiene su botón):
   - **Acceso de uso**: para saber qué app tienes abierta.
   - **Mostrar sobre otras apps**: para tapar la app bloqueada.
   - **Notificaciones**: para ver el aviso de «Bloqueo activo».

   No usa el permiso de accesibilidad, porque Google Play Protect bloquea la instalación de apps externas que lo piden.
2. **+ Añadir pegatina**: acerca la pegatina del escritorio, ponle nombre, elige «Solo bloquea» y marca las apps.
3. **+ Añadir pegatina**: acerca la pegatina escondida, elige «Solo desbloquea». Si no marcas ninguna app, desbloquea todas.

## Cambios

Cada cambio subido a `main` compila un APK nuevo automáticamente (pestaña **Actions**) y lo publica en **Releases**.
