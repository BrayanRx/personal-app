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
- **Prioridades**: hasta 5 compromisos con fecha (de una nota de la bóveda), con avance, estado (cumplida, a tiempo, en riesgo, vencida), botones +1/−1 y la siguiente acción; el avance vuelve a la bóveda en «Prioridades — registro».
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

### Registro de caprichos: ¿valió la pena?

Para encontrar el punto donde gastar más ya casi no sube el disfrute. En "Caprichos de hoy", **Registrar capricho** abre un formulario de menos de 15 segundos:

- **monto** en S/ (obligatorio, mayor que 0) y **disfrute** 1–10 con un deslizador (obligatorio);
- **categoría** (chips de la lista configurable; sin elegir cuenta como "Otro"), **con quién** (Solo, Amigos, Familia, Pareja, Otro), **¿lo recordaré en un mes?** (sí/no) y una **nota** de una línea, todo opcional;
- fecha y hora automáticas (la fecha se puede cambiar). Desde la lista del mes se edita o borra cada registro.

Si registras algo hoy y la billetera tiene saldo, Aura dice cuánto queda para caprichos hoy: el tope de "Caprichos de hoy" menos lo registrado hoy después de ingresar el saldo (no cambia el cálculo de la billetera).

**¿Valió la pena?** (mes en curso): total, número de registros y disfrute promedio. Con **8 o más** registros además:
- **disfrute por cada S/ 10** por categoría = disfrute promedio ÷ costo promedio × 10, de mayor a menor;
- **curva por tramo de costo** (por defecto 0–40, 40–100, 100–250 y más de 250; cada tramo incluye su tope): disfrute promedio por tramo y la marca **"aquí se aplana"** en el primer tramo cuyo promedio sube menos de 1 punto frente al tramo anterior con datos;
- % de registros que se recordarían en un mes y disfrute promedio **solo** vs. **acompañado**.

Con menos de 8: "Faltan datos" en vez de conclusiones.

Bloque **opcional** en «Finanzas del mes» (si falta o viene a medias, valores por defecto; con `"activo": false` se ocultan el botón y la tarjeta):

```json
{ "caprichosRegistro": { "activo": true,
    "categorias": ["Comida", "Salida", "Cultura", "Paseo", "Compras", "Otro"],
    "tramos": [40, 100, 250] } }
```

**Nota en la bóveda**: los registros se guardan en el celular y Aura escribe `Caprichos — registro AAAA-MM.md` en la carpeta sincronizada, con las mismas reglas que el registro de finanzas (como máximo una vez por minuto y al salir; sin permiso de escritura no escribe y avisa). Ejemplo **ficticio**:

```markdown
# Caprichos — registro 2030-03

_Escrito: 9-mar 21:05. Lo escribe Aura: no lo edites a mano; registra o corrige en la app._

## Registros
| Fecha | Monto | Categoría | Disfrute | Con quién | ¿Recordaré? | Nota |
|---|---:|---|---:|---|---|---|
| 2030-03-09 19:30 | 25 | Comida | 7 | Amigos | sí | menú del día |

## Disfrute por cada S/ 10
| Categoría | Registros | Disfrute | Costo promedio | Por S/ 10 |

## Curva por tramo de costo
| Tramo (S/) | Registros | Disfrute promedio | |

## Datos (para Aura)
(bloque json con todos los registros del mes)
```

Al abrir Finanzas, si la nota del mes trae registros que no están en el celular (por ejemplo, tras reinstalar), se suman; los que borraste en la app no vuelven.

**En la app**: casillas por semana, grupo (se marca solo cuando todo está pagado; tocarlo marca/desmarca todo) e ítem; mantener presionado → "Pagué otro monto" (el planificado aparece tachado); "N semanas sobre lo planeado" por bolsa; "+ Añadir" en Otros (S/ o US$, se guarda en la app y en el registro, no en la nota); ingresos plegables; "Sin plan para enero" con "Copiar diciembre" (respeta `hasta`, todo pendiente).

**Registro hacia la bóveda**: Aura escribe `Finanzas — registro AAAA-MM.md` en la misma carpeta, con "Último cambio: … · escrito: …", una tabla (concepto, planificado, real, pagado el, cuenta), los ingresos y un bloque `json` con el estado completo. Se reescribe como máximo una vez por minuto tras cambios y al salir de la pantalla; **nunca** modifica «Finanzas del mes». Necesita permiso de **escritura** en la carpeta: si solo tiene lectura, la pantalla pide volver a elegirla. Si al abrir Finanzas el registro de la bóveda es más nuevo que el del celular, pregunta cuál conservar (sin fusión automática).

**Recordatorios** (opcionales, apagados por defecto): a las 9:00, "Hoy: Inversión (Banco B) S/ 250" o "Hoy vencen 3 pagos: S/ 228,8", y el día de cada ingreso.

## Mente (retos con Claude)

Pestaña **Mente**. Ejercicios de aprendizaje que haces con Claude (retos de negocio, inglés, cálculo…): pides un reto con un prompt, lo lees y respondes en Aura, lo envías y ves la evaluación.

### Navegación en carpetas

```
Mente
├─ Retos de negocio            (siguiente paso + último puntaje)
│   ├─ Resumen                 (barras, promedio de 5, "Para la próxima", recordatorio y prompts)
│   ├─ <reto más reciente>  [actual]
│   ├─ <retos anteriores> …    (más nuevo primero)
│   ├─ Mejores modelos de negocio   (solo en "retos-negocio")
│   └─ Banco de frases              (solo si el ejercicio trae "frases"; con buscador)
└─ Ajustes
```

Migas de pan tocables arriba ("Mente › Cálculo mental › …"); **Atrás** sube un nivel. El nivel abierto se conserva al rotar o volver a la app, y la notificación de un ejercicio abre su carpeta.

### Un reto: la nota completa, en vivo

- Encabezado con tema, fecha, estado y puntaje, y la barra de acciones (**Copiar prompt** según el estado y **Abrir en Obsidian**).
- Aura lee la **nota real** del reto (campo `nota`) desde la **carpeta de Mente** (Ajustes), quita el frontmatter y la parte por encabezados `## `. Cada sección es plegable; "Fuentes" y "Relacionadas" empiezan plegadas.
- La sección `seccionRespuesta` (pendiente) se reemplaza por el **formulario**: un campo por cada elemento de `campos` (alto según `lineas`), borrador local, **Enviar** y **Copiar «pista»**.
- La sección `seccionEvaluacion` (evaluado) muestra arriba la **rúbrica** del JSON (nombre de cada eje, puntaje y motivo) y debajo el markdown de la nota.
- **En vivo**: relee al abrir, al volver a la app y al deslizar hacia abajo; mientras la pantalla está visible revisa cada ~5 s si la nota cambió. Muestra "Actualizado hh:mm".
- Sin permiso de la carpeta o sin la nota: muestra lo del JSON en las mismas secciones, con el aviso "Da acceso a la carpeta Mente…".
- Markdown: encabezados, negrita, cursiva, listas (anidadas, numeradas, tareas), tablas, citas, **callouts** de Obsidian (`> [!tip]`, plegables con `-`), código, `[[Nota]]`, `[[Nota|alias]]` y `[[Nota#Encabezado|alias]]` (abren Obsidian), enlaces http. Los bloques `dataview` se ocultan con "(se ve en Obsidian)".

### Datos

Aura lee la nota de la carpeta sincronizada cuyo nombre contiene **`Mente — estado`** (la escribe Claude). Todos los campos nuevos son opcionales: lo que falta se oculta. Ejemplo **ficticio** con un ejercicio genérico (funciona sin código propio):

```json
{ "version": 1, "vault": "Mi Bóveda", "carpetaMente": "Mente",
  "ejercicios": [ {
    "id": "calculo-mental", "nombre": "Cálculo mental", "carpeta": "Mente/Cálculo",
    "promptNuevo": "Dame un reto…", "promptEvaluar": "Evalúa mi cálculo…", "promptPista": "Dame una pista…",
    "dias": ["lun", "jue"], "hora": "19:00",
    "seccionRespuesta": "Mi cálculo", "seccionEvaluacion": "Revisión", "etiquetaVersion": "Solución",
    "ejes": [ { "id": "rapidez", "nombre": "Rapidez" }, { "id": "exactitud", "nombre": "Exactitud" } ],
    "campos": [ { "id": "resultado", "etiqueta": "Resultado y pasos", "lineas": 4 } ],
    "frases": [ { "en": "to follow up", "es": "hacer seguimiento", "fecha": "2030-01-05" } ],
    "retos": [
      { "id": "2030-01-05", "fecha": "2030-01-05", "tema": "Propinas de un grupo",
        "nota": "Mente/Cálculo/2030-01-05 · Cálculo — Propinas.md", "estado": "evaluado", "puntaje": 7,
        "ejes": { "rapidez": 4, "exactitud": 3 },
        "respuesta": { "resultado": "…" },
        "evaluacion": { "version": "…", "motivos": { "exactitud": "Se olvidó redondear." }, "proxima": "Redondea antes." } }
    ] } ],
  "mejoresModelos": [
    { "titulo": "Kioscos de libros", "origen": "reto", "fecha": "2030-01-05", "puntaje": 18,
      "ejes": { "cliente": 4, "numeros": 3 }, "motivos": { "numeros": "Falta el costo del local." },
      "rubros": ["Cultura"], "resumen": "…", "version": "…", "prueba": "…",
      "nota": "Mente/Negocios/Modelos/Kioscos de libros.md", "fuente": "Mente/Negocios/2030-01-05 · Kioscos.md" }
  ] }
```

- Sin `campos`, el formulario usa los seis de negocio (Cliente · Cómo cobras + números · Por qué ahora · Tu ventaja · Qué lo mataría · Prueba barata). Sin `ejes`, los nombres salen de las claves con tildes repuestas (`numeros` → "números"). El total es /25 (o 5 por eje si el ejercicio declara menos de cinco).
- `evaluacion.realista` (nombre viejo) se lee como `evaluacion.version`.
- Los **mejores modelos** pertenecen al ejercicio `retos-negocio`: ordenados por puntaje, con chips de rubro, origen ("Reto", "Tu idea", "Idea de Claude") y filtro. Cada uno abre **su propia nota** (`nota`, en vivo y por secciones) y **Ver origen** abre `fuente`. Sin permiso: resumen, rúbrica con motivos, versión y prueba del JSON.

### Carpeta de Mente y rutas

En **Mente › Ajustes › Carpeta de Mente** eliges la carpeta `Mente` de tu bóveda (o la bóveda entera) con permiso de **solo lectura**. Las rutas del JSON son relativas a la bóveda: Aura quita el prefijo `carpetaMente/` y baja carpeta por carpeta comparando nombres exactos (NFC; sensible a tildes y a signos como "·", "—", "«»"). El listado se cachea y se vuelve a listar si una ruta no aparece.

### Respuestas

**Enviar** escribe en la nota cuyo nombre contiene **`Mente — respuestas desde Aura`** (carpeta sincronizada; mismo permiso de escritura que Finanzas). Solo reescribe su primer bloque `json` y conserva el resto:

```json
{ "version": 1, "respuestas": {
    "calculo-mental": { "2030-01-05": { "resultado": "…", "enviado": "2030-01-05T19:30:00-05:00" } },
    "ingles":         { "2030-01-05": { "texto": "…", "enviado": "2030-01-05T20:10:00-05:00" } } } }
```

Dos ejercicios con un reto del mismo id no se pisan. El formato plano de la v0.10 (`{ "<idReto>": {…} }`) se lee como de `retos-negocio` y se migra al escribir. Borradores y "respondido localmente" usan la clave `<idEjercicio>/<idReto>`.

### Recordatorios y fondo

- **Recordatorio** los `dias` a la `hora` del ejercicio, con la acción **Copiar prompt**; tocarlo abre la carpeta del ejercicio. No avisa en días con agenda propia (`customDays`) ni si ese día ya hay un reto con esa fecha.
- **Fondo** (opcional, apagado por defecto): una línea con el siguiente paso ("Reto pendiente: …").

## Prioridades (compromisos con fecha)

Aura lee la primera nota de la carpeta sincronizada cuyo nombre contiene **«Prioridades — JSON»** y toma su primer bloque ```json (mismas reglas que finanzas y Mente: solo se procesa si cambió; un JSON inválido no toca la copia local y el error queda en el estado de la sincronización). La nota la escribe Claude; Aura solo la lee. Ejemplo (datos ficticios):

```json
{
  "version": 1,
  "actualizado": "2031-03-08",
  "prioridades": [
    {
      "id": "huerto",
      "titulo": "Entrevistas a jardineros",
      "proyecto": "Huerto Vertical",
      "inicio": "2031-03-01",
      "fecha": "2031-03-31",
      "meta": 15,
      "unidad": "entrevistas",
      "avance": 4,
      "siguiente": "Llamar a Ana",
      "principal": true
    },
    { "id": "cuento", "titulo": "Borrador del cuento", "fecha": "2031-04-05" },
    {
      "id": "lanzamiento", "titulo": "Publicar la versión beta", "fecha": "2031-04-10", "meta": 1, "unidad": "hecho",
      "detalle": [
        { "texto": "Cerrar el formulario de alta", "hecho": true },
        { "texto": "Probar con 3 usuarios", "hecho": false },
        "Escribir la nota de lanzamiento",
        {
          "texto": "Escribir a Ana Ficticia", "hecho": false,
          "descripcion": "Por WhatsApp, antes del viernes.",
          "asunto": "Consulta breve",
          "mensaje": "Hola, Ana.\n\n¿Tienes 15 minutos el [día]?"
        }
      ]
    }
  ]
}
```

- Obligatorios: `id`, `titulo`, `fecha` (AAAA-MM-DD). Los elementos sin ellos se ignoran y la pestaña lo avisa. Todo lo demás es opcional.
- **Máximo 5.** Si hay más, quedan las 5 de fecha más cercana a hoy (primero las que vienen, luego las vencidas más recientes) y la pestaña avisa cuántas quedaron fuera.
- `avance` es el avance a la fecha `actualizado`. **Avance mostrado = `avance` + movimientos registrados en la app DESPUÉS del día `actualizado`** (los del mismo día se asumen ya incluidos). Así, cuando Claude actualiza la nota con el avance nuevo y la fecha de hoy, nada se cuenta dos veces. Sin `actualizado`, cuentan todos los movimientos.
- Estado: **Cumplida** si avance ≥ meta; **Vencida** si pasó la fecha sin cumplir; **A tiempo** si avance/meta ≥ fracción del plazo transcurrido entre `inicio` y `fecha` (sin `inicio`, a tiempo hasta la fecha); **En riesgo** si está por debajo. Sin `meta`: «Sin meta» hasta que vence.
- Cada tarjeta: título, proyecto, fecha y días que faltan, barra de avance (con una marca en la fracción del plazo transcurrido), «4 de 15 entrevistas», la siguiente acción y botones **+1** (con nota corta opcional, p. ej. «Ana, Vivero Sur») y **−1**. Tocar la siguiente acción la marca como hecha: queda en el historial y la próxima la define la nota.
- **`detalle`** (opcional): desglose de pasos. Cada paso es un texto o `{ "texto": "…", "hecho": true|false }`; ausente o vacío, no se muestra nada. Cada paso se identifica por su **texto normalizado** (sin mayúsculas, tildes, espacios repetidos ni punto final), no por su posición: reordenar la lista no cambia cuáles están hechos; cambiar el texto sí crea un paso nuevo. Los pasos repetidos (mismo texto normalizado) se ignoran.
- En la tarjeta, bajo la barra: «Pasos: 2 de 5» y un botón para desplegar el desglose (plegado por defecto; se recuerda por tarjeta mientras la app está abierta). Desplegado: casillas, con los hechos tachados y al final. Tocar una casilla registra un movimiento `paso`. Un paso está hecho si el JSON trae `"hecho": true` **o** si un movimiento `paso` posterior a `actualizado` lo marca; el último movimiento manda sobre el JSON (también para desmarcar). Los pasos no cambian el avance numérico (+1/−1).
- **Descripción y mensaje de un paso** (opcionales, solo cuando el paso es un objeto): `descripcion`, `asunto` y `mensaje`. El mensaje conserva sus saltos de línea (`\n`); el asunto es de una línea. Cambiarlos no cambia si el paso está hecho (el paso se sigue identificando por `texto`). Una nota sin estos campos funciona igual que antes.
  - En la tarjeta, un paso con descripción o mensaje se comporta distinto: la casilla marca o desmarca, y tocar el texto despliega su contenido. Un ✉ indica que trae mensaje.
  - Desplegado: descripción, asunto y el mensaje completo en un recuadro con texto seleccionable, y botones **Copiar**, **Copiar asunto** (si hay) y **Compartir** (hoja de compartir de Android, `text/plain`, con asunto si hay). Tras copiar aparece «Copiado» con la acción **Marcar hecho**: copiar no es enviar, así que nunca se marca solo. Si el mensaje tiene texto entre corchetes (`[día]`), avisa «Completa lo que está entre [ ]», sin bloquear.
  - En la tarjeta `principal`, el primer paso pendiente con mensaje se muestra aunque el desglose esté plegado.
  - **Privacidad:** la descripción, el asunto y el mensaje no se escriben en «Prioridades — registro», ni en el fondo, ni en registros del sistema. Al registro solo va el texto del paso. Nada se envía automáticamente y no se piden permisos nuevos.
- **Fondo** (opcional, apagado por defecto): la prioridad con `"principal": true` o, si no hay, la de fecha más cercana sin cumplir: `31-mar · entrevistas 5/15 · faltan 21 días`.

### Nota «Prioridades — registro»

Los movimientos se guardan en el teléfono y Aura escribe `Prioridades — registro.md` en la carpeta sincronizada (como «Finanzas — registro»: como máximo una vez por minuto tras cambios y al salir de la pestaña; requiere permiso de escritura). Al abrir la pestaña, Aura suma los movimientos de esa nota que no tenga localmente (p. ej. tras reinstalar). No la edites a mano:

````markdown
# Prioridades — registro

_Escrito: 2031-03-10 09:30. Lo escribe Aura: no lo edites a mano; los compromisos viven en «Prioridades — JSON»._

## Compromisos

| id | Título | Avance | Meta | Estado | Fecha |
|---|---|---:|---:|---|---|
| huerto | Entrevistas a jardineros | 5 | 15 | A tiempo | 2031-03-31 |
| lanzamiento | Publicar la versión beta | 0 | 1 | A tiempo | 2031-04-10 |

## Pasos

- **Publicar la versión beta** (lanzamiento): 2 de 3
    - [x] Cerrar el formulario de alta
    - [x] Probar con 3 usuarios
    - [ ] Escribir la nota de lanzamiento

## Historial

| Fecha y hora | id | Movimiento | Nota | Paso |
|---|---|---|---|---|
| 2031-03-10 09:00 | lanzamiento | paso | Probar con 3 usuarios | hecho |
| 2031-03-10 08:10 | huerto | hecha | Llamar a Ana |  |
| 2031-03-09 18:05 | huerto | +1 | Ana, Vivero Sur |  |

## Datos (para Aura)

```json
{ "version": 1, "movimientos": [
  { "id": "a1b2c3d4", "prioridad": "huerto", "at": "2031-03-09T18:05", "tipo": "+1", "nota": "Ana, Vivero Sur" },
  { "id": "e5f6a7b8", "prioridad": "huerto", "at": "2031-03-10T08:10", "tipo": "hecha", "nota": "Llamar a Ana" },
  { "id": "c9d0e1f2", "prioridad": "lanzamiento", "at": "2031-03-10T09:00", "tipo": "paso", "nota": "Probar con 3 usuarios", "hecho": true } ] }
```
````

`tipo` es `"+1"`, `"-1"`, `"hecha"` (la nota es el texto de la acción) o `"paso"` (la nota es el texto del paso y `hecho` su nuevo estado). La sección «Pasos» solo aparece si algún compromiso trae `detalle`. Para que Claude actualice los pasos: copiar a `"hecho"` el estado de la sección «Pasos» y poner `actualizado` en la fecha de hoy. Para que Claude actualice la nota de prioridades: sumar al `avance` los movimientos posteriores a `actualizado` y poner `actualizado` en la fecha de hoy.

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
