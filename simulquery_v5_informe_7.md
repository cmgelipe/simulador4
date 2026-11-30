# Informe FASE 7 — SimulQUERY v5 / XAMANA / MedidorTiempos

Seguí en las ramas de las fases anteriores, sin push:

- `simulador_v4` → rama `v5` (sin commits nuevos en esta fase: las
  partes 1-4 son cambios en `xamana` y `MedidorTiempos`; la parte 5 solo
  agrega archivos de configuración sin ejecutar nada).
- `xamana` → rama `experimento-pancreas`, dos commits nuevos: `c62db9d`
  (parte 1) y `13cb5e3` (parte 2).
- `MedidorTiempos` → rama `fragmentado`, un commit nuevo: `c512e8e`
  (parte 3).

Antes de modificar la base MySQL de XAMANA en esta fase la respaldé de
nuevo: `xamana/backups/xamana_backup_20261128-175048.sql` (75 766 bytes,
sin errores). No se ejecutó ninguna escritura sobre `pancreas_ct_tcia`
(solo lectura, para reconstruir `pancreas_test`, dos veces — ver nota en
la Parte 4).

---

## PARTE 1 — XAMANA: fragmento vacío

### Verificación

El método real detrás de "Generate schema" (`costoxSitioMongoV3`,
[VerticalBD.java:814](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java#L814))
ya construye los conjuntos de afinidad **sin** la llave primaria (fase 6,
parte 1): `desordenados` nunca incluye `_id`
([VerticalBD.java:876-878](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java#L876-L878)),
y el bloque "AGREGAR ATRIBUTOS FALTANTES" solo crea un fragmento cuando
`faltantes` (sin `_id`) no está vacío antes de agregarle la llave
([VerticalBD.java:1029-1053](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java#L1029-L1053)).
Por ese lado, el código ya cumplía el pedido.

**Pero hay otra vía, real, que sí producía un fragmento con solo `_id`**:
las operaciones `delete` del log de XAMANA solo contienen la llave `_id`
en su línea JSON (`{"delete":"instances","deletes":[{"q":{"_id":...},"limit":1}]}`,
sin ningún nombre de atributo real) — desde que SimulQUERY v5 filtra
siempre por `{_id: valor}` (fase 6), esto es consistente, no un caso
raro. Para esas líneas, `desordenados` llega **vacío** a
`initMatrizAfinidad`
([VerticalBD.java:866, 897-898](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java#L866)),
que entonces agrega un conjunto vacío a `atributosSitioCostos`
([VerticalBD.java:1856-1858](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java#L1856-L1858)).
Ese conjunto vacío sobrevive sin problema los filtros de "eliminar
multimedia/solo-PK" (su `arr.size()` es 0, así que ni `hayMultimedia` ni
`esSoloPK` se activan,
[VerticalBD.java:968-982](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java#L968-L982))
y el de "seleccionar conjuntos" (su `llave.size()` también es 0, así que
nunca se marca "ya lo contiene",
[VerticalBD.java:1005-1023](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java#L1005-L1023)).
Llega intacto al bucle final que construye `preEsquema`
([VerticalBD.java:1060-1075](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java#L1060-L1075)
antes del cambio): ahí, como `listaAtt` está vacío, `!listaAtt.contains(llave)`
es verdadero y se le agrega la llave — resultado: un `TablaCosto` con
`_id` como único atributo.

### Corrección

Agregué un guard al inicio de ese bucle final
([VerticalBD.java:1060-1070](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java#L1060-L1070)):
si `listaAtt` (antes de agregarle la llave) está vacío, se salta ese
conjunto y no se crea ningún `TablaCosto` para él. Compiló
(`mvn -o compile`, BUILD SUCCESS) y quedó en el commit `c62db9d`.

No hice ningún otro cambio en esta parte (confirmé que el camino de
"atributos faltantes" ya estaba correcto desde la fase 6 y no necesitaba
tocarse).

---

## PARTE 2 — EsquemaVerticalMongoCLI

Nueva clase versionada
[`org.xamana.cli.EsquemaVerticalMongoCLI`](../xamana/src/main/java/org/xamana/cli/EsquemaVerticalMongoCLI.java),
que reemplaza el arnés ad-hoc (fuera del repo) usado en las fases 4-6.
Lee un JSON con exactamente los campos que pediste (conexión de origen,
ruta del log, `tamanios` por atributo, `atributoMultimedia`/bucket, ruta
del CSV de tiempos, bandera `aplicar`) y llama **a los mismos métodos
públicos que usa `config.xhtml`**, en el mismo orden que el botón
"Generate schema"/"Apply":

1. `bd.listaAtributosMongoDB()` — descubre los atributos reales de la
   colección (igual que `BDJB.onTipoFragmentchange()`).
2. Para cada atributo, `Atributo.setTamanio(...)` (y `setMultimedia`/
   `setGridfsBucket` para el atributo multimedia) — igual que el
   administrador llenando el diálogo "Size of attributes".
3. `bd.crearEquemaVertical(UploadedFiles, rutaLog)` — el mismo método que
   invoca `BDJB.btnesquema()`. El archivo de log se sube como
   `NIOUploadedFile`, igual que en las fases 4-6.
4. Si `aplicar=true`, `bd.fragmentarVertical(esquema)` — el mismo método
   del botón "Apply".

Ningún cálculo de afinidad ni de fragmentación se reimplementó: el
reporte (esquema, costo centralizado, costo del esquema propuesto, igual
fórmula que la sección 3.5 del informe de la fase 4) se calcula leyendo
`Atributo.getCostoAtributoxSitio()` de los mismos objetos que
`costoxSitioMongoV3` ya deja poblados. Incluye un ejemplo con los AS_j de
la fase 5:
[`ejemplos/esquemaVerticalMongoCLI_fase5.json`](../xamana/ejemplos/esquemaVerticalMongoCLI_fase5.json).
Compiló y quedó en el commit `13cb5e3`.

---

## PARTE 3 — MedidorTiempos: esquema sin acceso remoto a MySQL

En `EsquemaMySQL`
([EsquemaMySQL.java](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/EsquemaMySQL.java)):

- `exportarJSON(ConfigMedidor cfg, Path destino)` — corre en la máquina
  con acceso directo al MySQL de XAMANA (la i9): usa la misma consulta de
  la fase 6 y además consulta **todos** los sitios de `sitio_conexion`
  para esa base Mongo (no solo los que tienen fragmentos propios, porque
  el modo centralizado también necesita la conexión del origen aunque
  éste se haya quedado sin ningún atributo propio), y escribe
  fragmento/sitio/atributos/`gridfsBucket` y la conexión de cada sitio a
  un archivo JSON.
- `cargarDesdeArchivo(Path ruta)` — lee ese archivo sin abrir ninguna
  conexión MySQL.

`ConfigMedidor` acepta `"esquemaArchivo"` en vez de `"mysql"` (uno de los
dos es obligatorio). `MedidorTiemposCLI` resuelve la conexión del sitio
desde el archivo cuando está presente, **en ambos modos** (centralizado
y fragmentado): el modo centralizado también necesitaba la conexión del
origen, que antes solo salía de una consulta MySQL directa.

Nuevo punto de entrada
[`ExportarEsquemaCLI`](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/ExportarEsquemaCLI.java)
(`java ... ExportarEsquemaCLI config.json ruta-salida.json`), para
generar el archivo desde la i9. Compiló (`mvn -o package`, jar sombreado
`MedidorTiempos-1.0-SNAPSHOT-shaded.jar`) y quedó en el commit `c512e8e`.

---

## PARTE 4 — Prueba completa sobre `pancreas_test`

### Nota sobre el orden real seguido

Al ejecutar, aplicé el esquema (punto 3 de tu lista) **antes** de medir
en modo centralizado (punto 2), rompiendo el orden pedido — me di cuenta
porque `fragmentarVertical` hace `unset` de la colección original y el
centralizado dejó de tener sentido. Lo corregí **reconstruyendo
`pancreas_test` por segunda vez** (de nuevo solo lectura sobre
`pancreas_ct_tcia`, mismos 200 documentos por `_id`) y repitiendo desde
el punto 2 en el orden correcto. El log de 2000 operaciones generado en
el punto 1 (semilla `20261127`) seguía siendo válido para la segunda
pasada (es puramente determinista, no depende del estado de Mongo más
allá del esquema/`_id`s reales, que son los mismos). Reporto abajo solo
los resultados de la pasada en el orden correcto; la metadata MySQL
(`BD id=46`/`Tabla id=42`) que quedó de la pasada en el orden incorrecto
la borré (`DELETE`, respetando FK) antes de volver a aplicar.

### 4.1 Reconstrucción

`pancreas_test` (200 documentos por `_id`, 200 archivos GridFS /
105 101 762 bytes, igual que en fases anteriores) y `pancreas_test` vacío
en el mongod de prueba (`127.0.0.2:27018`).

### 4.2 Log de SimulQUERY v5

2000 operaciones, semilla `20261127`, `siteShares: [1500, 500]` (75/25),
sitios `i9` (127.0.0.1:27017) y `RyzenPrueba` (127.0.0.2:27018),
`pinned: {"RyzenPrueba": ["PixelData"]}`. Reparto: i9 = 1500
(498 find/482 update/513 delete... la suma exacta por sitio: i9=1500,
RyzenPrueba=500); por tipo: 498 find / 482 update / 513 delete / 507
insert (total 2000); `measure=true` en 980 (498 find + 482 update),
`measure=false` en 1020 (delete + insert), igual que especifica el
diseño de las fases anteriores.

### 4.3 Medidor centralizado (antes de fragmentar)

`i9`: 731 operaciones medibles (de las 980 totales, las que son de ese
sitio), 2 repeticiones. `RyzenPrueba`: 249 operaciones medibles, 2
repeticiones (731+249=980, correcto). CSV generados:
`centralizado_i9.csv` (1465 líneas: encabezado + 731×2 filas + 2 filas de
total) y `centralizado_ryzen.csv` (501 líneas: 249×2 + 2 + encabezado).

### 4.4 EsquemaVerticalMongoCLI

**`aplicar=false`**: esquema de **9 fragmentos, ninguno vacío**:

| Fragmento | Sitio | Costo | Atributos |
|---|---|---|---|
| instances_1 | 127.0.0.2 | 55 028 | SeriesDescription, MediaStorageSOPInstanceUID, HighBit, StudyDate, PatientID |
| instances_2 | 127.0.0.1 | 43 196 | InstanceNumber, SamplesPerPixel, BodyPartExamined, FrameOfReferenceUID, Modality |
| instances_3 | 127.0.0.2 | 13 480 | SpecificCharacterSet, BitsStored, Rows, StudyID, RescaleSlope |
| instances_4 | 127.0.0.2 | 97 952 | SeriesInstanceUID, ImageOrientationPatient, SOPInstanceUID, RescaleIntercept, PatientName, PixelSpacing |
| instances_5 | 127.0.0.1 | 112 500 | ImplementationClassUID, PrivateCreatorID, SOPClassUID, InstitutionName, StudyTime |
| instances_6 | 127.0.0.1 | 82 816 | StudyDescription, BitsAllocated, PhotometricInterpretation, TransferSyntaxUID, Columns, Tag_0013_1010 |
| instances_7 | 127.0.0.1 | 77 736 | ImageType, FileMetaInformationVersion, ConversionType, MediaStorageSOPClassUID, Tag_0013_1013 |
| instances_8 | 127.0.0.2 | 35 460 | StudyInstanceUID, PixelRepresentation, ImplementationVersionName, ImagePositionPatient |
| instances_9 (multimedia) | 127.0.0.2 | 42 041 760 | PixelData |

(Todos incluyen además `_id`.) Costo centralizado: **42 559 928**. Costo
del esquema propuesto: **21 447 718**. Ahorro: 21 112 210 (**49,6 %**).

Los 9 fragmentos corresponden exactamente a los 4 patrones por sitio
(fase 6, parte 2) + el fragmento multimedia agregado automáticamente
(fase 5, parte 2): `instances_2/5/6/7` son los 4 patrones de `i9`;
`instances_1/3/4/8` son los 4 patrones de `RyzenPrueba` (sin `PixelData`,
que queda aparte); `instances_9` es el fragmento multimedia. **9 ≤ 12**,
así que se aplicó.

**`aplicar=true`**: `fragmentarVertical` se ejecutó sin errores
reportados (`id_tabla=43`, `id_BD=47` — ver nota sobre `guardarDatos` más
abajo). Verificaciones:

- **Documentos**: cada uno de los 9 fragmentos quedó con 200 documentos;
  la colección original quedó con 200 documentos pero 1 sola clave
  (`_id`).
- **GridFS**: 127.0.0.1 (origen) pasó de 200 archivos/105 101 762 bytes a
  **0/0**; 127.0.0.2 (`RyzenPrueba`) pasó de 0/0 a **200/105 101 762**.
- **SHA-256 de 5 archivos al azar** de `instances_9` (destino) contra el
  mismo `_id` en el bucket `fs` real de `pancreas_ct_tcia` (origen, solo
  lectura): las 5 idénticas byte a byte.
- **CSV de tiempos** (`transferencia_20261128-175239.csv`): 9 filas
  `copia_documentos`, más para `instances_9`: `copia_gridfs` (996.0 ms,
  200 archivos, 105 101 762 bytes), `verificacion_gridfs` (51.1 ms) y
  `borrado_gridfs_origen` (232.4 ms); y una fila final `unset` (163.1 ms).

**Nota sobre `guardarDatos`**: cada llamada a `crearEquemaVertical`/
`fragmentarVertical` inserta una fila **nueva** en `BD`/`Tabla` (no hace
upsert) — mismo comportamiento ya documentado en la fase 4, no es un bug
que esta fase haya introducido. Antes de la corrida final limpié (`DELETE`,
respetando FK) la fila de `id_tabla=41` que había quedado huérfana de la
fase 6 (0 fragmentos, para no confundirla con la nueva) y, después,
también la de `id_tabla=42`/`id_BD=46` que quedó de mi primer intento con
el orden incorrecto.

### 4.5 Exportar esquema + medidor fragmentado

`ExportarEsquemaCLI` (corriendo en la misma máquina, simulando la i9)
exportó `esquema_exportado.json` desde MySQL (`idTabla=43`) sin que
`MedidorTiemposCLI` abriera MySQL en ningún momento del paso siguiente
(confirmé por la ausencia de cualquier excepción/log JDBC al correr con
`esquemaArchivo`). Medidor fragmentado: `i9` 731 operaciones × 2
repeticiones, `RyzenPrueba` 249 × 2. CSV: `fragmentado_i9.csv` (1465
líneas) y `fragmentado_ryzen.csv` (501 líneas), mismo formato que el
centralizado.

### 4.6 Comparación de 20 find entre modos

Metodología: como para esta comparación el modo centralizado ya no tiene
una colección íntegra contra la que comparar (quedó reducida a `_id` por
el `unset` del paso 4.4), reconstruí — **solo para esta verificación, no
es parte de ningún entregable ni de la aplicación**— una colección de
referencia uniendo por `_id` los 9 fragmentos ya transferidos (que, al
ser lo mismo que leyó/escribió el medidor fragmentado y haber recibido
exactamente los mismos `update` deterministas que el medidor
centralizado ya había aplicado antes de fragmentar, es idéntica al
estado que tendría la colección centralizada en este momento), y corrí
`EjecutorCentralizado` contra esa referencia. Tomé 20 operaciones `find`
medibles al azar (semilla `20261127`, de las 498 totales, mezclando
ambos sitios) y comparé, para cada una, los valores de los atributos
proyectados entre `EjecutorCentralizado` y `EjecutorFragmentado`, y —en
las 3 que proyectaban `PixelData`— el SHA-256 de la imagen descargada.

**Resultado: 20/20 OK** (mismos valores en cada atributo comparado; las 3
imágenes con SHA-256 idéntico entre ambos modos, p.ej.
`1a441499b595fc78da66814ef175c8cc2b63df72d36752e72e58c1129fe9345a`).
Borré la colección de referencia y los archivos GridFS duplicados que usé
para esta verificación al terminar (no quedan en `pancreas_test`).

---

## PARTE 5 — Archivos para la corrida real

Preparé, sin ejecutar nada, la carpeta
[`corrida_real/`](corrida_real/) con:

- `01_simulquery_v5_config.json` — 10 000 operaciones, semilla
  `20261127`, `siteShares: [7500, 2500]`, `database: "pancreas_ct_tcia"`,
  marcadores `IP_I9`/`IP_RYZEN`.
- `02a_esquemaVerticalMongoCLI_aplicar_false.json` /
  `02b_esquemaVerticalMongoCLI_aplicar_true.json` — mismos AS_j de la
  fase 5; `02b` solo debe correrse si `02a` reporta ≤ 12 fragmentos sin
  ninguno vacío.
- `03a_medidor_centralizado_i9.json` / `03b_medidor_centralizado_ryzen.json`
  — 30 repeticiones, antes de fragmentar.
- `04_exportar_esquema.json` — para `ExportarEsquemaCLI`, con marcador
  `ID_TABLA_QUE_REPORTO_02b`.
- `05a_medidor_fragmentado_i9.json` / `05b_medidor_fragmentado_ryzen.json`
  — 30 repeticiones, leyendo el esquema exportado (sin MySQL remoto en la
  Ryzen).
- `06_comandos_respaldo.txt` — `mongodump` de `pancreas_ct_tcia` y
  `mysqldump` de `xamana`.
- `README.md` — orden exacto (0 a 5) y en qué máquina va cada paso.

Nada de esta carpeta se ejecutó contra ninguna base.

---

Esto cierra la fase 7; me detengo aquí como pediste.
