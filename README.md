# Aura

App Android que muestra cada día un **fondo de pantalla** y una **frase motivadora**, con la hora en una tipografía fina y elegante (Jost ExtraLight, estilo "S I L E N C E").

## Descargar

**[⬇ Descargar Aura (última versión)](https://github.com/BrayanRx/personal-app/releases/latest/download/Aura.apk)** · [Todas las versiones](https://github.com/BrayanRx/personal-app/releases)

Android 8.0 o superior. Al abrir el APK, permite "Instalar apps desconocidas" para tu navegador.
Las versiones están firmadas siempre con la misma clave, así que cada nueva se instala encima sin perder tus fotos, frases ni agenda.

## Qué hace
- **Fondo animado** (live wallpaper): hora en vivo, fecha, frase del día. Funciona en inicio y bloqueo (según el fabricante).
- **Modo estático solo para bloqueo**: genera la imagen (fondo + frase) y la fija con `WallpaperManager.FLAG_LOCK`; opcionalmente se regenera cada medianoche (WorkManager).
- **Fondos** importados desde la galería (copiados dentro de Aura), rotan uno por día; se pueden reordenar, eliminar o fijar para hoy.
- **Finanzas**: checklist del mes desde una nota de la bóveda, con disponible, resto, proyección de flujo hasta el próximo ingreso y un registro que vuelve a la bóveda.
- **Sueño**: recordatorios para desconectar, dormir y despertar según tu agenda, registro de cada noche y gráfico semanal contra la meta de 7 h 45. Pausa la música al desconectar.
- **Importar frases** desde archivo JSON o pegando desde el portapapeles; botón para copiar un prompt listo para Claude.
- Estilos **Minimal** (centrado) y **Cristal** (tarjetas con desenfoque real).
- **Agenda**: comidas, entrenamiento, estudios y planes. Rutinas semanales, diarias o de una fecha concreta, con calendario en la app; las de hoy se dibujan en el fondo (la siguiente resaltada, las pasadas atenuadas).

## Formato JSON de agenda
```json
{
  "activities": [
    { "title": "Desayuno", "category": "comida", "time": "07:30", "days": ["lun","mar","mie","jue","vie"] },
    { "title": "Examen de Cálculo", "category": "estudio", "time": "10:00", "date": "2026-11-25" }
  ]
}
```
`category`: comida | entrenamiento | estudio | plan | otro. Sin `days` ni `date` = todos los días.
### Días con agenda propia
Para días en que la rutina semanal no aplica (torneos, viajes, feriados):

```json
{
  "version": 1,
  "customDays": ["2026-11-22"],
  "activities": [
    { "title": "Torneo", "category": "plan", "time": "12:00", "date": "2026-11-22" },
    { "title": "Gimnasio", "category": "entrenamiento", "time": "18:00", "days": ["lun","mie"], "skip": ["2026-11-25"] }
  ]
}
```

- **`customDays`** (raíz, opcional): en esas fechas solo se muestran las actividades con `date` igual a ese día; las recurrentes y diarias se ocultan. Sueño tampoco programa Dormir ni Despertar ese día, salvo que tenga los suyos con fecha.
- **`skip`** (por actividad, opcional): oculta esa actividad recurrente solo en las fechas indicadas.
- En la app: **mantén presionado un día** del calendario → "Solo agenda propia este día". Los días marcados desde la nota se gestionan en la nota; los de la app, en la app.
- Los planes con fecha de hace más de 30 días se ocultan del calendario (no se borran).

Cada actividad recibe un ID estable (hash de título, hora, días y fecha), así que importar o sincronizar dos veces lo mismo no duplica nada.

## Sincronización con Obsidian

Aura puede leer **sola** la agenda y las frases desde dos notas de tu bóveda (por ejemplo, sincronizada con Obsidian Sync). Editas la nota en la PC, llega al celular y Aura la aplica, sin copiar ni pegar.

1. En la app: **Fondo → Sincronización con Obsidian → Elegir carpeta** y selecciona la carpeta que contiene las dos notas (por ejemplo `Documents/obsidian/Aura`). Se elige una sola vez.
2. Aura busca en esa carpeta (sin subcarpetas):
   - la nota de **agenda**: un `.md` cuyo nombre contiene `Rutina diaria`;
   - la nota de **frases**: un `.md` cuyo nombre contiene `Frases para la app`.
3. De cada nota usa el primer bloque ` ```json `; si no hay, el primer bloque de código; si tampoco, el texto completo.

**Cuándo se revisa:** al abrir Aura, cuando el fondo animado se hace visible (como máximo cada 15 min) y antes de generar el bloqueo estático. Solo se vuelve a leer una nota si cambió (fecha de modificación o, si no hay, tamaño). "Sincronizar ahora" fuerza la lectura.

**Qué reemplaza:**
- Agenda: las actividades que vienen de la nota se **reemplazan** en cada sincronización; las creadas en la app se conservan. En la app, las de la nota aparecen marcadas con «nota».
- Frases: el banco completo se reemplaza por el de la nota.
- Si algo falla (permiso revocado, nota borrada, JSON inválido) **no se borra nada**: el error se muestra en la sección Sincronización y se reintenta en la próxima revisión.

Ejemplo de nota de agenda:

````markdown
# Rutina diaria — JSON para la app Aura

Cualquier texto antes o después del bloque se ignora.

```json
{ "version": 1, "activities": [
  { "title": "Desayuno", "category": "comida", "time": "07:30", "days": ["lun","mar","mie","jue","vie"] }
] }
```
````

Se lee la nota `.md` y no un `.json` aparte porque Obsidian Sync siempre sincroniza notas, mientras que "otros tipos de archivo" requieren activarse.

## Sueño

Pestaña **Sueño**. Activa "Desconectar, dormir y despertar" (en Android 13+ pide permiso de notificaciones).

- **Detección por título** en la agenda de cada día (sin distinguir mayúsculas ni tildes): actividades que empiezan con `Desconectar`, `Dormir` y `Despertar`. Si un día no tiene alguna, no se programa nada para ese evento.
- **Recordatorios** (canal "Sueño"):
  - a la hora de *Dormir*: "Hora de dormir. Meta: 7 h 45" con el botón **Me voy a dormir**;
  - a la hora de *Despertar*: "Buenos días" con el botón **Desperté**.
  - Los mismos botones están en la app. Si no registraste la hora de dormir, al abrir la app te pregunta "¿A qué hora te dormiste anoche?".
- **Registro** en `sleep.json`: una entrada por noche (`night`, `sleep`, `wake`, `goalMin`). La noche lleva la fecha del día en que te acostaste; la madrugada (antes de las 12:00) cuenta como la noche anterior, y la duración cruza la medianoche. Cada noche se puede editar o borrar.
- **Vista**: barras de los últimos 7 días con la meta (7 h 45), promedio y noches que cumplieron la meta. Opcional en el fondo: "ANOCHE 6 H 50" en la tarjeta de agenda.

### Pausar la música al desconectar
A la hora de *Desconectar*, Aura envía la tecla multimedia **Pausa** (`AudioManager.dispatchMediaKeyEvent`): funciona con Spotify y cualquier app de música, sin APIs de terceros. La notificación "Hora de desconectar" trae **5 min más**, que reanuda la música y la vuelve a pausar 5 minutos después (una sola vez). Se puede desactivar con "Pausar música al desconectar".

### Alarmas
Se usan alarmas inexactas (`setAndAllowWhileIdle`, ±unos minutos), así que no hace falta el permiso de alarmas exactas. Se reprograman al abrir la app, tras cada sincronización de la bóveda, tras cada aviso y al reiniciar el teléfono. Si el ahorro de batería las retrasa, la pestaña Sueño muestra un aviso con acceso directo a los ajustes de la app (Batería → Sin restricciones).

## Finanzas (checklist del mes)

Pestaña **Finanzas**. Lee el plan del mes desde una nota de la carpeta sincronizada cuyo nombre contiene **`Finanzas del mes`** (primer bloque `json`; se relee solo si cambió; un JSON inválido no borra nada y el error aparece en Sincronización). La nota es opcional.

```json
{ "version": 1, "mes": "2026-12", "moneda": "PEN", "tipoCambio": 3.5,
  "presupuesto": 3000, "saldoInicial": 850, "feriados": ["2026-12-08", "2026-12-25"],
  "ingresos": [
    { "id": "familia", "nombre": "Familia", "dia": 5, "monto": 900, "variable": true, "margen": 2, "cuenta": "Banco B" },
    { "id": "trabajo", "nombre": "Trabajo", "dia": 15, "monto": null, "habil": "anterior", "cuenta": "Banco A" }
  ],
  "semanal": [
    { "id": "comida", "nombre": "Comida", "montoMes": 600, "semanas": "lunes", "cuenta": "Banco A", "detalle": "Mercado y pasajes" },
    { "id": "ocio", "nombre": "Ocio", "montoMes": 350, "semanas": "lunes" } ],
  "grupos": [ { "id": "fijos", "nombre": "Fijos", "items": [
    { "id": "streaming", "nombre": "Streaming", "monto": 10, "moneda": "USD", "dia": 3 },
    { "id": "celular", "nombre": "Celular", "monto": 40, "dia": 10 },
    { "id": "gimnasio", "nombre": "Gimnasio", "monto": 90, "dias": [1, 15] } ] } ],
  "items": [
    { "id": "ahorro", "nombre": "Ahorro", "monto": 300, "despuesDe": "trabajo" },
    { "id": "inversion", "nombre": "Inversión", "monto": 250, "dia": 1, "pagadoAntes": true, "cuenta": "Banco B" } ],
  "otros": [ { "id": "curso", "nombre": "Curso", "monto": 120, "dia": 20, "hasta": "2027-02" } ] }
```

Alias en inglés: `month`, `currency`, `exchangeRate`, `budget`, `openingBalance`, `holidays`, `income`, `weekly`, `groups`, `extras`, `name`, `amount`, `day`, `days`, `until`, `after`, `paidBefore`, `account`.

**Reglas de cálculo**
- **USD → soles**: `monto × tipoCambio`, redondeado a 0,1 ("US$ 10 ~ S/ 35").
- **Semanales**: `"dia1"` = días 1–7, 8–14, 15–21, 22–28 y 29–fin; `"lunes"` = bloques lunes–domingo cortados por el mes. Con `montoMes`, cada semana recibe `montoMes × días / díasDelMes` (el total del mes es exactamente `montoMes`); con `montoPorSemana`, `monto × días / 7`.
- **`dias`**: el monto se reparte en partes iguales, una casilla por fecha (Gimnasio 90 → 2 × 45).
- **`hasta`**: el ítem deja de aparecer desde el mes siguiente.
- **`pagadoAntes`**: empieza marcado y no resta del disponible.
- **Ingresos**: `"habil": "anterior"` mueve fines de semana y `feriados` al día hábil anterior (25-dic-2026 → 24). Con `margen`, se muestra "~5-dic (±2)"; al marcarlo como recibido se pide el monto real.
- **Comprometido** = semanales del mes + todos los ítems (usa el monto real si lo hay). **Resto** = presupuesto − comprometido.
- **Disponible hoy** = saldo inicial + ingresos recibidos − lo marcado como pagado.
- **Proyección**: día a día hasta fin de mes con lo pendiente (ítems por `dia`/`dias`, semanas por su inicio, `despuesDe` en la fecha de su ingreso; sin fecha = día 1) y los ingresos esperados en el **peor caso** (día + margen). Muestra el saldo mínimo del mes y alerta si el saldo baja de 0 antes de un ingreso.

> El ejemplo es **ficticio**. No pongas datos reales en este repositorio: tus montos viven solo en tu bóveda y en el celular. Un test (`PrivacyTest`) falla si vuelven a entrar nombres o montos personales conocidos.

**Semanas**: con `"semanas": "lunes"` la pantalla muestra el rango real ("Semana 1 · mar 1 – dom 6 dic", "Semana 5 · lun 28 – jue 31 dic") y, arriba de las bolsas, el **total de la semana** ("Esta semana (lun 7 – dom 13): S/ 214,5") con una casilla que marca todas las bolsas de esa semana a la vez, porque se transfiere un solo monto semanal. Si la nota no trae `semanas`, la pantalla ofrece elegir "Del día 1" o "Lunes a domingo"; si la trae, manda la nota.

**Ingresos extra**: en Ingresos, **+ Añadir ingreso** (nombre, monto en S/ o US$, fecha y "Ya lo recibí"). Recibido: suma al disponible y al presupuesto del mes ("Presupuesto (+ S/ Y extra)"), así que el resto sube lo mismo. Pendiente: solo entra en la proyección, en su fecha. Se editan o borran tocándolos; se guardan en la app y en el registro (tabla "Ingresos extra"), nunca en la nota del plan.

**Caprichos de hoy** (bloque opcional): una billetera que cubre los **necesarios** de cada día (comidas, pasajes) y los **caprichos**. Aura reconoce el bloque por su contenido (`necesariosPorDia`), así que la clave puede llamarse como quieras:

```json
"billetera": {
  "nombre": "Billetera (necesarios + caprichos)",
  "semanas": "lunes",
  "necesariosPorDia": {
    "lun": [ { "nombre": "Comida", "monto": 10, "hora": "13:00" } ],
    "mar": [ { "nombre": "Comida", "monto": 10, "hora": "13:00" } ],
    "mie": [ { "nombre": "Comida", "monto": 10, "hora": "13:00" } ],
    "jue": [ { "nombre": "Comida", "monto": 10, "hora": "13:00" } ],
    "vie": [ { "nombre": "Comida", "monto": 10, "hora": "13:00" } ],
    "sab": [ { "nombre": "Comida", "monto": 5, "hora": "10:00" } ],
    "dom": []
  }
}
```

Al ingresar el saldo (**Actualizar saldo**, teclado numérico):
1. **Días que faltan** = de hoy al fin de la semana, incluido hoy (lunes = 7, domingo = 1).
2. **Necesarios pendientes** = los de hoy cuya hora aún no llega + todos los de los días siguientes.
3. **Caprichos de hoy** = (saldo − necesarios pendientes) ÷ días que faltan, redondeado a 0,1. Si no alcanza: 0 y "Te faltan S/ X para los necesarios de la semana".

Ejemplo con los datos de arriba: miércoles 09:00 con S/ 100 → pendientes S/ 35, 5 días → **S/ 13** hoy; a las 15:00 → S/ 15. Si el saldo se quedó viejo (pasó la hora de algún necesario desde que lo ingresaste), se descuenta solo y se muestra con "~" y "actualiza tu saldo". No hay casillas ni historial: solo se guarda el último saldo y su hora, nunca en el registro. Las horas se editan en la nota. Opcional: la línea "Caprichos hoy: S/ 13" en el fondo animado (apagada por defecto).

**En la app**: casillas por semana, grupo (se marca solo cuando todo está pagado; tocarlo marca/desmarca todo) e ítem; mantener presionado → "Pagué otro monto" (el planificado aparece tachado); "N semanas sobre lo planeado" por bolsa; "+ Añadir" en Otros (S/ o US$, se guarda en la app y en el registro, no en la nota); ingresos plegables; "Sin plan para enero" con "Copiar diciembre" (respeta `hasta`, todo pendiente).

**Registro hacia la bóveda**: Aura escribe `Finanzas — registro AAAA-MM.md` en la misma carpeta, con "Último cambio: … · escrito: …", una tabla (concepto, planificado, real, pagado el, cuenta), los ingresos y un bloque `json` con el estado completo. Se reescribe como máximo una vez por minuto tras cambios y al salir de la pantalla; **nunca** modifica «Finanzas del mes». Necesita permiso de **escritura** en la carpeta: si solo tiene lectura, la pantalla pide volver a elegirla. Si al abrir Finanzas el registro de la bóveda es más nuevo que el del celular, pregunta cuál conservar (sin fusión automática).

**Recordatorios** (opcionales, apagados por defecto): a las 9:00, "Hoy: Inversión (Banco B) S/ 250" o "Hoy vencen 3 pagos: S/ 228,8", y el día de cada ingreso.

## Mente (retos con Claude)

Pestaña **Mente**. Todo el ciclo de un reto se hace dentro de Aura: pides el reto a Claude, lo lees, lo respondes, lo envías y ves la evaluación.

**Lectura.** Aura lee una nota de la carpeta sincronizada cuyo nombre contiene **`Mente — estado`** (la escribe Claude; Aura solo la lee). Ejemplo **ficticio**:

```json
{ "version": 1, "vault": "Mi Bóveda",
  "ejercicios": [ {
    "id": "negocios", "nombre": "Retos de negocio",
    "promptNuevo": "Dame un reto nuevo…", "promptEvaluar": "Evalúa mi reto de negocios…", "promptPista": "Dame una pista…",
    "dias": ["lun", "jue"], "hora": "19:00",
    "retos": [
      { "id": "r1", "fecha": "2026-11-26", "tema": "Lavandería por suscripción", "nota": "Retos/r1.md",
        "estado": "evaluado", "puntaje": 17,
        "ejes": { "cliente": 4, "numeros": 2, "momento": 3, "ventaja": 4, "riesgo": 4 },
        "tendencia": "Más personas viven solas en departamentos pequeños…",
        "pregunta": "¿Quién pagaría cada semana y cuánto?",
        "respuesta": { "cliente": "…", "numeros": "…", "momento": "…", "ventaja": "…", "riesgo": "…", "prueba": "…" },
        "evaluacion": { "realista": "Empezar con un solo edificio…", "motivos": { "numeros": "Falta el costo por pedido." }, "proxima": "Calcula el margen." } },
      { "id": "r2", "fecha": "2026-11-30", "tema": "Comida para mascotas", "nota": "Retos/r2.md", "estado": "pendiente" }
    ] } ],
  "mejoresModelos": [
    { "titulo": "Tutorías por audio", "origen": "claude", "fecha": "2026-11-15", "puntaje": 21,
      "ejes": { "cliente": 5, "numeros": 4 }, "rubros": ["Educación"], "resumen": "…", "nota": "Ideas/tutorias.md" }
  ] }
```

Los campos nuevos (`tendencia`, `pregunta`, `respuesta`, `evaluacion`, `mejoresModelos`) son opcionales: si faltan, la pantalla los oculta.

**Escritura.** Al **Enviar**, Aura escribe en la nota cuyo nombre contiene **`Mente — respuestas desde Aura`** (misma carpeta; si no existe, la crea). Solo reescribe su primer bloque `json` y conserva el resto del texto y las demás respuestas:

```json
{ "version": 1, "respuestas": { "r2": { "cliente": "…", "numeros": "…", "momento": "…", "ventaja": "…", "riesgo": "…", "prueba": "…", "enviado": "2026-12-01T19:30:00-05:00" } } }
```

Usa el mismo permiso de escritura que el registro de Finanzas (si la carpeta se eligió solo con lectura, vuelve a elegirla).

**Pantalla:**
- **Progreso**: barras con el puntaje (/25) de cada reto evaluado; al tocar una barra, sus cinco ejes. Debajo: último, promedio de los últimos 5 y "Para la próxima: <eje más bajo>" (con tildes: `numeros` → "números").
- **Reto actual** (el más reciente): título, fecha, tendencia (con scroll) y pregunta guía.
  - `pendiente`: seis campos (Cliente · Cómo cobras + números · Por qué ahora · Tu ventaja · Qué lo mataría · Prueba barata) con **borrador guardado** al escribir. **Enviar** escribe la respuesta, marca el reto como respondido en la app y ofrece **Copiar «Evalúa mi reto de negocios»**. También **Copiar «pista»**.
  - `respondido`: tu respuesta (solo lectura) y **Copiar prompt de evaluación**.
  - `evaluado`: tu respuesta, la **rúbrica** (cinco ejes con puntaje y motivo), la **versión realista**, "Para la próxima" y **Pedir reto nuevo**.
  - **Abrir en Obsidian** siempre (`obsidian://open?vault=…&file=…`; la bóveda se corrige en Ajustes de Mente).
- **Historial** (desplegable): retos anteriores (fecha · tema · puntaje · estado); al tocar uno, su detalle en solo lectura.
- **Mejores modelos de negocio**: ordenados por puntaje, con chips de rubro y origen ("Reto", "Tu idea", "Idea de Claude"); filtro por rubro; al tocar uno, resumen, ejes y **Abrir en Obsidian**.
- **Copiar prompt** copia al portapapeles y abre la app de Claude si está instalada; si no, muestra "Prompt copiado".
- **Recordatorio** los `dias` a la `hora` del ejercicio, con la acción **Copiar prompt**. No avisa en días con agenda propia (`customDays`) ni si ese día ya hay un reto con esa fecha.
- **Fondo** (opcional, apagado por defecto): una línea con el siguiente paso ("Reto pendiente: …").

## Fondos

- Cuadrícula de miniaturas en el **orden de rotación**, con la de **hoy** marcada.
- Toca una miniatura para **Usar hoy** (solo por hoy), **Mover antes / después** o **Eliminar** (con confirmación). **Agregar** suma imágenes al final; **Borrar todo** pide confirmación.
- El orden se guarda en `images/order.json`.
- **Las imágenes se copian (reescaladas) dentro de Aura**: puedes borrar las originales de tu galería y el fondo no cambia.

## Formato JSON de frases
```json
{
  "version": 1,
  "quotes": [
    { "text": "La disciplina es el puente entre las metas y los logros.", "author": "Jim Rohn" },
    { "text": "Hoy se construye.", "date": "2026-12-01" }
  ]
}
```
También acepta `[ "frase", ... ]`, alias en español (`frases`, `frase`, `autor`, `fecha`) y respuestas envueltas en ```` ```json ````.
Las frases con `date` se muestran exactamente ese día; el resto rota. El import manual fusiona sin duplicar; la sincronización reemplaza el banco.

## Compilar
- Android Studio: abrir la carpeta y ejecutar `app`.
- CLI: `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk` (se instala como "Aura Dev", aparte de la versión publicada).
- CI: cada push ejecuta tests y compila el APK de prueba (artefacto `aura-debug-apk`).

## Publicar una versión
1. Sube `versionCode` y `versionName` en `app/build.gradle.kts`.
2. Fusiona a `main`. CI compila el APK firmado y crea el Release `vX.Y.Z` automáticamente.

La firma usa los secrets `AURA_KEYSTORE_BASE64`, `AURA_KEYSTORE_PASSWORD`, `AURA_KEY_ALIAS` y `AURA_KEY_PASSWORD`. Si faltan, el Release se omite con un aviso.

## Limitaciones conocidas (Android, no de la app)
- Ninguna app puede ocultar el reloj del sistema en la pantalla de bloqueo. Si se ven dos relojes, desactiva "Mostrar hora".
- Algunas capas (MIUI/HyperOS, ciertas One UI) no muestran fondos animados en el bloqueo: usar el modo estático.

## Próximos pasos
- Marcar actividades como hechas y racha semanal.
- Clima (Open-Meteo, sin API key).

## Licencia
Código bajo licencia [MIT](LICENSE). La fuente Jost se distribuye bajo SIL Open Font License 1.1 (`licenses/Jost-OFL.txt`).
