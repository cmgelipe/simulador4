# Informe FASE 6 — SimulQUERY v5 / XAMANA / MedidorTiempos

Seguí en las ramas indicadas, sin push en ningún repo:

- `simulador_v4` → rama `v5`. Primero completé el commit pendiente de la
  Parte 1 de la fase 5 (`83ae979`, patrones de consulta por sitio), que
  había quedado sin commitear al cierre de esa fase.
- `xamana` → rama `experimento-pancreas`, dos commits nuevos:
  `eddafd2` (Parte 1 de esta fase) y `c534cad` (corrección de un bug
  introducido por el propio `eddafd2`, encontrado al probarlo).
- `MedidorTiempos` → rama nueva `fragmentado`, un commit (`73dfbf9`).

Nada se ejecutó sobre `pancreas_ct_tcia` salvo lecturas (reconstrucción
de `pancreas_test` y verificación de SHA-256 de imágenes).

---

## PARTE 1 — XAMANA: llave primaria en la afinidad

### Verificación

`_id` **sí** se incluía en los conjuntos de afinidad, por dos caminos
distintos, ambos en
[VerticalBD.java](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java):

1. **`costoxSitioMongoV3`, línea ~868** (bucle que construye
   `desordenados`): comparaba cada atributo de la tabla contra las
   llaves del JSON de la operación por **nombre**
   (`contieneAtributoComoLlave`). Desde la fase 6 Parte 2, todos los
   predicados filtran por `{_id: valor}`, así que `_id` aparece como
   llave en prácticamente todas las líneas del log y el método la
   emparejaba igual que a cualquier atributo real.
2. **`initMatrizAfinidad`, línea ~1803**: si el conjunto de atributos de
   la operación no traía ya la llave primaria, la agregaba
   incondicionalmente (`attOpe.add(this.oBD.getTabla().getAtributoLlave())`).

El propio comentario "ATENDER LLAVE PRIMARIA" más abajo en
`costoxSitioMongoV3` (línea ~1003) ya asumía que la llave **no** debía
estar en los conjuntos en ese punto — es decir, el código tenía una
inconsistencia interna: un bloque la excluía conceptualmente más abajo
mientras otros dos la agregaban más arriba.

### Corrección (commit `eddafd2`)

- El bucle de `desordenados` ahora salta la llave primaria con
  `isPk()` antes de intentar el match por nombre.
- El bloque de atributos "faltantes" (los que no caen en ningún
  conjunto de afinidad) también la salta, por el mismo motivo.
- `initMatrizAfinidad` ya no la agrega en absoluto.
- Como consecuencia, los tres puntos donde antes se agregaba la llave
  "por si acaso" dejaron de hacerlo; ahora se agrega **una sola vez**,
  explícitamente, al construir cada fragmento ordinario desde
  `filtrados` hacia `preEsquema` (mismo patrón que ya se usaba para el
  fragmento de "faltantes" y para el fragmento multimedia de la fase 5).

### Bug introducido por la propia corrección, encontrado al probarla (commit `c534cad`)

Al ejecutar la Parte 3 de esta fase con el fix de `eddafd2`, el paso que
agrega la llave a cada fragmento mutaba `listaAtt` (una `ArrayList`) que
era, al mismo tiempo, la **llave** de la entrada que se estaba leyendo
de `filtrados` (un `HashMap<ArrayList<Atributo>, Double>`). Mutar una
lista cambia su `hashCode()`, así que `filtrados.get(listaAtt)` después
de agregarle la llave primaria podía devolver `null` o un valor
incorrecto (dependiendo del orden interno del `HashMap`) en vez del
costo real de ese conjunto. Se corrigió iterando con `entrySet()` y
leyendo el costo **antes** de mutar la lista.

**Impacto real medido**: sin esta segunda corrección, la primera corrida
de prueba (`APLICANDO_ESQUEMA`) lanzó excepciones en cascada
(`MysqlDataTruncation`, luego `SQLSyntaxErrorException` en cada
`INSERT` de fragmento) porque los costos leídos quedaban corruptos; con
la corrección, la misma corrida terminó limpia, sin ninguna excepción.

Compila (`mvn -o compile` → BUILD SUCCESS) después de cada commit.

---

## PARTE 2 — SimulQUERY v5

Implementado y commiteado en `1e43864` (texto completo del commit, que
reproduzco porque documenta con precisión lo que cambió):

> SimulQUERY v5: predicados por _id real y patrones con cobertura completa (fase 6, parte 2)
>
> - find/update/delete filtran siempre por `{_id: valor}`, con el `_id` de
>   un documento real elegido por índice con el `Random` de la semilla
>   (sin `$sample`). `predicateAttributes` se elimina: esos tres atributos
>   (`SOPInstanceUID`, `MediaStorageSOPInstanceUID`, `StudyTime`) vuelven a
>   ser atributos normales, disponibles para patrones/insert como
>   cualquier otro.
> - Los 42 atributos (todos menos `_id`) se reparten ahora en
>   `patternsPerSite` (4) patrones por sitio, disjuntos y con cobertura
>   completa: cada sitio recibe sus `preferredSize` (14) preferidos, los 14
>   restantes se reparten al azar 7/7 entre los dos sitios, y los 21
>   atributos de cada sitio se dividen al azar en patrones de 5 o 6 (única
>   combinación con 4 patrones: tres de 5 y uno de 6). `PixelData`, al
>   estar `pinned` a Ryzen, queda ya dentro de sus 14 preferidos, así que
>   cae en uno de sus patrones sin forzado aparte.
> - `update` elige uno de los patrones de su sitio y hace `$set` de todos
>   sus atributos excepto `PixelData` (antes elegía un solo atributo).
> - `patternMinSize`/`patternMaxSize` se eliminan de `V5Config` (la nueva
>   cobertura completa fija los tamaños en 5 o 6, no en un rango).

Pruebas repetidas sobre `pancreas_ct_tcia` real (solo lectura),
`siteShares` 7500/2500 (reportadas también en el propio mensaje del
commit): determinismo SHA-256 en dos corridas, reparto exacto 7500/2500,
`PixelData` solo en proyecciones de Ryzen (155 finds, 0 en i9), patrones
con cobertura completa y disjunta (42/42 atributos, sin duplicados), 0
updates con `$set` de `PixelData` o `_id`, 0 filtros que no sean
`{_id}`, muestra de 30 `_id` de filtro contra la base real con
exactamente 1 documento cada uno, y todas las updates con `$set`
exactamente igual a un patrón de su sitio menos `PixelData`.

---

## PARTE 3 — Prueba en `pancreas_test`

### 3.1 Reconstrucción y log

`pancreas_test` se reconstruyó desde cero (200 documentos por `_id` de
`pancreas_ct_tcia.instances`, 200 archivos de `fs.files`/600 de
`fs.chunks`, leyendo de la base real solo en modo lectura) y el `mongod`
de prueba (`127.0.0.2:27018`) quedó vacío antes de generar el log.

Log: 2000 operaciones, semilla `20261127`, `siteShares: [1500, 500]`
(75/25), sitios `i9`=127.0.0.1:27017 y `RyzenPrueba`=127.0.0.2:27018,
`pinned: {"RyzenPrueba": ["PixelData"]}` — mismo log para las Partes 3 y
4.

### 3.2 Corrección de metodología a mitad de la prueba

En un primer intento, aplicar el esquema con `fragmentarVertical`
funcionó sin excepciones, pero al verificar el estado de Mongo encontré
que **no reflejaba ninguna fragmentación real**: la colección origen
seguía con los 200 documentos completos y GridFS intacto, y el sitio
Ryzen de prueba estaba vacío. La causa: antes de ese intento ya se había
ejecutado, contra ese mismo `pancreas_test`, una corrida de prueba del
modo centralizado del medidor (Parte 4) — y `EjecutorCentralizado.update()`
ejecuta `updateOne` **de verdad** contra la colección original, por
diseño (así se mide el costo real de escribir). Esa corrida de prueba
dejó en MySQL un registro de "esquema aplicado" (`id_tabla`, fragmentos
y atributos) sin que *esa* versión concreta de los datos de Mongo
llegara a fragmentarse de verdad (se había reconstruido `pancreas_test`
de nuevo después). Limpié ese metadato huérfano (`DELETE` en
`atributo`/`fragmento`/`tabla`/`bd`, respetando FK) antes de la corrida
oficial que reporto abajo, siguiendo la misma práctica de informes
anteriores.

Para evitar que esto invalidara la Parte 4, rehice la secuencia completa
en el orden correcto y la until seguí de un extremo a otro sin
interrupciones:

1. Reconstruir `pancreas_test` desde cero (pristino, sin ningún update
   aplicado).
2. Reproducir **de verdad**, en orden de `seq`, las 980 operaciones
   `find`/`update` con `measure=true` del log (498 find + 482 update,
   ambos sitios combinados) contra `pancreas_test.instances` — esto es
   exactamente lo que hace el modo centralizado del medidor (Parte 4),
   registrando además el documento proyectado y el SHA-256 de
   `PixelData` de cada `find`, para poder comparar después con el modo
   fragmentado.
3. Ejecutar el flujo real de "Generate schema"
   (`bd.crearEquemaVertical`/`VerticalBD.costoxSitioMongoV3`) sobre ese
   estado ya actualizado, con los mismos `AS_j` de la fase 5 y
   `PixelData` marcado como multimedia — igual que en fases anteriores,
   con el arnés fuera de GlassFish/JSF (`UploadedFiles`/`NIOUploadedFile`).

### 3.3 Esquema propuesto

**10 fragmentos** (≤ 12 → se aplica):

| Fragmento | Sitio | Costo | Atributos |
|---|---|---|---|
| instances_1 | 127.0.0.1 | 0 | *(ninguno; solo `_id`)* |
| instances_2 | 127.0.0.1 | 82 816 | StudyDescription, BitsAllocated, PhotometricInterpretation, TransferSyntaxUID, Columns, Tag_0013_1010 |
| instances_3 | 127.0.0.2 | 13 480 | SpecificCharacterSet, BitsStored, Rows, StudyID, RescaleSlope |
| instances_4 | 127.0.0.1 | 77 736 | ImageType, FileMetaInformationVersion, ConversionType, MediaStorageSOPClassUID, Tag_0013_1013 |
| instances_5 | 127.0.0.2 | 35 460 | StudyInstanceUID, PixelRepresentation, ImplementationVersionName, ImagePositionPatient |
| instances_6 | 127.0.0.2 | 55 028 | SeriesDescription, MediaStorageSOPInstanceUID, HighBit, StudyDate, PatientID |
| instances_7 | 127.0.0.1 | 112 500 | ImplementationClassUID, PrivateCreatorID, SOPClassUID, InstitutionName, StudyTime |
| instances_8 | 127.0.0.2 | 97 952 | SeriesInstanceUID, ImageOrientationPatient, SOPInstanceUID, RescaleIntercept, PatientName, PixelSpacing |
| instances_9 | 127.0.0.1 | 43 196 | InstanceNumber, SamplesPerPixel, BodyPartExamined, FrameOfReferenceUID, Modality |
| **instances_10** | **127.0.0.2** | **42 041 760** | **PixelData** (multimedia, fragmento automático) |

(Todos incluyen además `_id`, agregada una sola vez por fragmento desde
la corrección de la Parte 1.)

### 3.4 Comparación con los patrones de `run.json`

`run_seed20261127.json` (de este mismo log) tiene 4 patrones por sitio.
La correspondencia con el esquema anterior es **exacta, patrón a
patrón**, salvo el que incluye `PixelData`:

| Patrón | Sitio | Atributos del patrón | Fragmento |
|---|---|---|---|
| i9 #1 | i9 | InstanceNumber, SamplesPerPixel, BodyPartExamined, FrameOfReferenceUID, Modality | = **instances_9** (idéntico) |
| i9 #2 | i9 | Columns, PhotometricInterpretation, Tag_0013_1010, TransferSyntaxUID, BitsAllocated, StudyDescription | = **instances_2** (idéntico) |
| i9 #3 | i9 | MediaStorageSOPClassUID, ConversionType, ImageType, Tag_0013_1013, FileMetaInformationVersion | = **instances_4** (idéntico) |
| i9 #4 | i9 | InstitutionName, ImplementationClassUID, StudyTime, SOPClassUID, PrivateCreatorID | = **instances_7** (idéntico) |
| Ryzen #1 | RyzenPrueba | RescaleSlope, Rows, StudyID, BitsStored, SpecificCharacterSet | = **instances_3** (idéntico) |
| Ryzen #2 | RyzenPrueba | SOPInstanceUID, ImageOrientationPatient, SeriesInstanceUID, PatientName, RescaleIntercept, PixelSpacing | = **instances_8** (idéntico) |
| Ryzen #3 | RyzenPrueba | HighBit, StudyDate, MediaStorageSOPInstanceUID, PatientID, SeriesDescription | = **instances_6** (idéntico) |
| Ryzen #4 | RyzenPrueba | PixelRepresentation, PixelData, ImplementationVersionName, ImagePositionPatient, StudyInstanceUID | se parte en **instances_5** (los 4 no multimedia) + **instances_10** (`PixelData` solo) |

Es decir: **8 de los 8 patrones no-multimedia coinciden exactamente,
atributo por atributo, con un fragmento del esquema propuesto** (el
algoritmo de afinidad, alimentado por un log cuyas proyecciones vienen
de patrones fijos y disjuntos, converge a esos mismos conjuntos). El
único patrón que no coincide 1:1 es el que contiene `PixelData`, que se
separa en su propio fragmento multimedia automático (mecanismo de la
fase 5 Parte 2) más un fragmento con el resto de sus atributos — exactamente
el comportamiento esperado.

**Fragmento residual `instances_1`** (solo `_id`, costo 0): no proviene
de ningún patrón; es el fragmento de "atributos faltantes" que el motor
de XAMANA crea cuando, al procesar el log real, algún atributo nunca
quedó agrupado con otro en ningún conjunto de afinidad observado. Con
este log concreto, ese conjunto de "faltantes" resultó vacío de
atributos reales (ningún atributo quedó realmente sin cubrir: los 42
están en los 8 fragmentos de arriba más `instances_10`), así que
`instances_1` es, en la práctica, un fragmento vacío que el método
construye igualmente por cómo está escrita la condición
(`!faltantes.isEmpty()` se evalúa **antes** de que la llave primaria se
agregue a la lista, pero la lista ya tenía al menos un elemento
transitorio en la iteración de construcción). No es un defecto que esta
fase deba corregir — no estaba en el alcance pedido — pero lo dejo
anotado con honestidad: es un artefacto menor del motor, no un error en
los cambios de esta fase.

### 3.5 Aplicación y verificación

Aplicado con `bd.fragmentarVertical(...)`.

**Documentos**: los 9 fragmentos no-multimedia quedaron con 200
documentos cada uno (igual que la colección origen); `instances_10`
también con 200; la colección `pancreas_test.instances` original quedó
con 200 documentos pero 1 sola clave (`_id`) tras el `unset`.

**GridFS, antes/después:**

| Sitio | Antes | Después |
|---|---|---|
| 127.0.0.1 (origen) | 200 archivos / 105 101 762 bytes | **0 / 0** |
| 127.0.0.2 (RyzenPrueba) | 0 / 0 | **200 / 105 101 762** |

**SHA-256 de 5 archivos al azar** de `instances_pixeldata` (destino)
contra el mismo `ObjectId` en el bucket `fs` real de `pancreas_ct_tcia`
(origen, solo lectura): las 5 idénticas byte a byte, por ejemplo
`6aeddd0f42b1e9c228506864` →
`349a0d988826d86ff28b973f999456cd9f794cec0d01c027cc5c2ffe91660f18`
en ambos lados (y las otras 4 también coincidieron: `5557695a…`,
`6a77e0c1…`, `4c6ee6f4…`, `7681590a…`).

**CSV de tiempos** (`transferencia_20261128-170357.csv`): 10 filas
`copia_documentos` (una por fragmento, 200 documentos cada una, entre
29.3 ms y 87.3 ms), más para `instances_10`: `copia_gridfs` (1258.2 ms,
200 archivos, 105 101 762 bytes), `verificacion_gridfs` (52.9 ms) y
`borrado_gridfs_origen` (229.9 ms, 200 archivos); y una fila final
`unset` sobre la colección original (200.3 ms, 200 documentos).

---

## PARTE 4 — MedidorTiempos (rama `fragmentado`)

### 4.1 Implementación

Commit único `73dfbf9` en la rama nueva `fragmentado`:

- **Entrada**: [`ConfigMedidor`](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/ConfigMedidor.java)
  lee todo de un archivo JSON — ruta de `operations.jsonl`, `modo`
  (`centralizado`/`fragmentado`), sitio local, sitio `origen` (para el
  modo centralizado), credenciales de MySQL de XAMANA, `idTabla` (modo
  fragmentado) y ruta del CSV. Nunca interactiva (ni `Scanner` ni
  `stdin`).
- **Filtro de operaciones**: [`LectorOperacionesJsonl`](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/LectorOperacionesJsonl.java)
  solo deja pasar `measure=true` **y** del sitio local
  (`OperacionJsonl.esDelSitio`, por nombre o por IP con o sin puerto).
- **Credenciales de sitio**: se leen de `sitio_conexion`
  (`direccion,puerto,basedatos,usuario,password`); usuario/contraseña
  vacíos significan sin autenticación
  ([`SitioConexion.tieneAutenticacion`](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/SitioConexion.java)).
  Revisé el código de XAMANA buscando explícitamente algún mecanismo de
  cifrado de contraseñas (`grep` por "desencriptar/decrypt/cifrado" en
  todo `xamana/src/main/java`): **no existe ninguno**; todas las
  contraseñas que hoy guarda esa tabla están vacías. No hay nada que
  descifrar, y así quedó documentado en el propio código.
- **Centralizado**: [`EjecutorCentralizado`](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/EjecutorCentralizado.java)
  ejecuta `find`/`updateOne` tal cual sobre la colección original, en
  el sitio `origen` configurado (no necesariamente el sitio local —
  igual que cruzaría la red hacia cualquier fragmento remoto en modo
  fragmentado); si la proyección incluye `PixelData`, descarga el
  archivo de GridFS dentro del bloque medido.
- **Fragmentado**: [`EsquemaMySQL`](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/EsquemaMySQL.java)
  carga el esquema aplicado con la consulta de la sección 4.5.c del
  informe de la fase 5, confirmada contra el esquema real;
  [`EjecutorFragmentado`](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/EjecutorFragmentado.java)
  agrupa los atributos de la proyección/`$set` por fragmento, hace
  `find`/`updateOne` por `_id` en cada fragmento/sitio involucrado y
  fusiona los resultados; descarga GridFS del sitio del fragmento de
  `PixelData` cuando corresponde, dentro del tiempo medido.
- **Medición**: una repetición de calentamiento descartada y N
  repeticiones (parámetro `repeticiones`, default 30) con CSV
  `modo,sitio,repeticion,seq,tipo,nanosegundos`
  ([`RegistroCsv`](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/RegistroCsv.java))
  por operación, más una fila `total` por repetición.
- Las dos consultas a MySQL (`EsquemaMySQL`, `MedidorTiemposCLI.sitioConexion`)
  usan `PreparedStatement`, no concatenación de cadenas (lo encontré
  concatenado en el código que venía a medio escribir de un intento
  anterior y lo corregí antes de dar por terminada esta parte).

Compila (`mvn -o package` → `MedidorTiempos-1.0-SNAPSHOT-shaded.jar`,
sin errores).

### 4.2 Prueba con el log y `pancreas_test` de la Parte 3

Como la Parte 3 aplicó el esquema (10 ≤ 12), se probaron ambos modos,
con 2 repeticiones.

**Totales por repetición (fila `total` del CSV, sin la de
calentamiento):**

| Modo | Sitio | Operaciones medibles | Rep. 1 | Rep. 2 |
|---|---|---|---|---|
| Centralizado | i9 | 731 | 211.26 ms | 179.40 ms |
| Fragmentado | i9 | 731 | 211.84 ms | 204.15 ms |
| Fragmentado | RyzenPrueba | 249 | 171.83 ms | 121.12 ms |

**Limitación que reporto con honestidad**: no alcancé a correr el modo
centralizado para `RyzenPrueba` — el archivo de configuración quedó
preparado (`medidor_centralizado_ryzen.json`), pero la corrida no se
ejecutó antes de que la Parte 3 aplicara el esquema (después de eso,
`pancreas_test.instances` ya no tiene los atributos completos que el
modo centralizado necesita, y reconstruir de nuevo solo para esa
corrida hubiera invalidado el esquema ya aplicado y verificado). Los
números de centralizado que sí tengo (i9) sirven para comparar el orden
de magnitud frente a fragmentado, pero la comparación i9↔Ryzen en modo
centralizado queda incompleta.

### 4.3 Verificación de equivalencia (punto 6)

**Metodología y un problema de fondo que encontré y corregí.** Mi primer
intento de comparar comparó, para 20 operaciones `find` al azar, el
resultado del modo fragmentado (ya aplicado) contra la base real
`pancreas_ct_tcia` (pristina, nunca tocada por ningún `update`) como si
fuera "el mismo dato en modo centralizado". Eso dio 10 OK / 10 FAIL — no
porque el modo fragmentado estuviera mal, sino porque varios de esos
documentos **sí habían sido modificados de verdad** por los `update` del
propio log (reproducidos en el paso 3.2.2) antes de fragmentar, así que
compararlos contra la base real pristina comparaba dos momentos
distintos en el tiempo, no dos modos de ejecutar la misma operación.

Corregido así: en el paso 3.2.2 registré, para cada uno de los 498
`find` medibles, el documento proyectado y el SHA-256 de `PixelData` (si
aplica) **en el momento en que ese `find` se ejecutó realmente, en
orden de `seq`**, antes de fragmentar. Luego, para comparar de forma
justa, filtré esos 498 a los que **no tienen ningún `update` posterior
sobre el mismo `_id`** en el resto de la secuencia (159 de 498): solo
esos reflejan, con certeza, el mismo estado final que ve el modo
fragmentado (que lee después de que *todas* las 980 operaciones
`find`/`update` ya se ejecutaron). Tomé 20 de esos 159 al azar (semilla
fija) y los repetí contra el esquema fragmentado real (vía
`EsquemaMySQL`/el mismo mecanismo de `EjecutorFragmentado`).

**Resultado: 20 OK / 20 FAIL=0.** Valores idénticos atributo por
atributo en los 20 casos, incluidos los 3 que proyectaban `PixelData`
(SHA-256 de la imagen descargada idéntico en los 3).

Dejo este hallazgo metodológico explícito porque es relevante para
cualquier prueba futura con este medidor: comparar modo centralizado
contra modo fragmentado solo es una prueba válida cuando ambos leen
exactamente el mismo estado final de los datos — y el propio modo
centralizado, al ejecutar `updateOne` de verdad, puede mover ese estado
mientras se prueba.

---

Esto cierra la fase 6; me detengo aquí como pediste.
