# DarkNet (v0.8.3)

App Android (minSdk 33 / targetSdk 35) para compartir internet por hotspot Wi-Fi y USB sin root usando **Shizuku**, `TestNetworkManager` y el motor nativo en Go (`libgojni.so`, `darknet-engine 1.1` con gVisor + TCP fast path IPv4/IPv6 + UDP relay + BBR).

## Funciones incluidas
- **Inicio:** encendido/apagado, velocidad ↓/↑ en vivo con gráfica de 60 muestras, estado de motor rápido/respaldo/VPN/ruta, monitor de estabilidad, barra de señal/batería/temperatura y seguimiento de cuota mensual.
- **Actividad:** totales Hoy / 7 días / Este mes, gráfico semanal, historial de sesiones y limpieza de historial.
- **Velocidad:** test Cloudflare (Ping, Bajada, Subida), comparador *Motor contra tu red*, detector de límite en video, renovación de IP (modo avión / datos móviles) y reinicio de datos.
- **Equipos:** lista de clientes Wi-Fi/USB y código QR Wi-Fi con contraseña ocultable.
- **Ajustes:** 23 opciones en DataStore (Motor rápido, USB, BBR, MTU, Sumar Wi-Fi y datos, Tema y 5 acentos, ícono de velocidad en barra de estado, 8 perfiles DNS + Automático en paralelo, Salir solo por VPN, Banda Wi-Fi 2.4/5/6 GHz, Plan de datos y ciclo, Apagar por inactividad, Avisos de conexión/estabilidad, Reiniciar datos si se traban, Protección térmica, Bloqueo biométrico con `FLAG_SECURE`, Shizuku + Registro y Diagnóstico de red).
- **Widget de inicio** y **Quick Settings Tile** en la barra de ajustes rápidos.

## Compilación
```bash
gradle assembleRelease
```
Para firmar el release propio, coloca tu keystore en `darknet-release.jks` (ignorado por git) o define `DARKNET_KEYSTORE_PASSWORD`, `DARKNET_KEY_ALIAS` y `DARKNET_KEY_PASSWORD`.
