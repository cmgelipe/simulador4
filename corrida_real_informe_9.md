# Informe FASE 9 — Corrida real, Paso 3a (`EsquemaVerticalMongoCLI`, `aplicar=false`)

Repo `xamana`, rama `experimento-pancreas` (sin commits nuevos — solo se
ejecutó la clase ya versionada en la fase 7,
[EsquemaVerticalMongoCLI.java](../xamana/src/main/java/org/xamana/cli/EsquemaVerticalMongoCLI.java)).
No se tocó ninguna base de datos ni GridFS: con `aplicar=false` el código
(líneas 132–146) nunca llama a `oBD.fragmentarVertical(...)`, solo a
`listaAtributosMongoDB()` y `crearEquemaVertical(...)` (lectura + cálculo).
No se hizo push en ningún repo.

## 0. Verificación previa de la configuración

Archivo usado:
[corrida_real/02a_esquemaVerticalMongoCLI_aplicar_false.json](02a_esquemaVerticalMongoCLI_aplicar_false.json).
Antes de ejecutar, completé los dos placeholders que trajo preparados
desde la fase 7 (`rutaLog`, `rutaCSVTiempos`, `rutaReporte` apuntaban a
`RUTA_...`) con las rutas reales dentro de `corrida_real/salida/`. El resto
del archivo ya estaba correcto, lo verifiqué así:

- **Origen**: `"ip": "192.168.100.14"`, `"puerto": "27017"`,
  `"basedatos": "pancreas_ct_tcia"`, `"coleccion": "instances"` — coincide
  exactamente con lo pedido.
- **AS_j**: el bloque `"tamanios"` tiene **43 entradas** (los 42 atributos
  de datos + `_id`), y los 43 valores coinciden uno a uno con la tabla de
  la sección 3.2 de `simulquery_v5_informe_5.md` (`PixelData: 525522`,
  `ImageOrientationPatient: 96`, `_id: 72`, etc. — comparación exacta, sin
  diferencias).
- **Multimedia**: `"atributoMultimedia": {"nombre": "PixelData", "bucket": "fs"}`
  — correcto.
- **Log de entrada**: `corrida_real/salida/mongod_seed20261127.log`, 10 000
  líneas (coincide con las 10 000 operaciones generadas y verificadas en la
  fase 8).

No hizo falta corregir ningún valor sustantivo del JSON, solo las tres
rutas de salida.

## 1. Esquema propuesto

Compilación de `xamana` previa: `mvn -o compile` → BUILD SUCCESS (sin
cambios de código). Ejecución:
`mvn -o org.codehaus.mojo:exec-maven-plugin:3.1.0:java -Dexec.mainClass=org.xamana.cli.EsquemaVerticalMongoCLI -Dexec.args="...02a_esquemaVerticalMongoCLI_aplicar_false.json"`.

**9 fragmentos, ninguno vacío** (todos tienen al menos 4 atributos de
datos además de `_id`; el límite de ≤12 se cumple con margen):

| Fragmento | Sitio | Costo | Atributos |
|---|---|---|---|
| instances_1 | 192.168.100.14 (i9) | 223 958.0 | InstanceNumber, SamplesPerPixel, BodyPartExamined, FrameOfReferenceUID, Modality |
| instances_2 | 192.168.100.10 (Ryzen) | 478 080.0 | SeriesInstanceUID, ImageOrientationPatient, SOPInstanceUID, RescaleIntercept, PatientName, PixelSpacing |
| instances_3 | 192.168.100.10 (Ryzen) | 171 136.0 | StudyInstanceUID, PixelRepresentation, ImplementationVersionName, ImagePositionPatient |
| instances_4 | 192.168.100.14 (i9) | 379 964.0 | ImageType, FileMetaInformationVersion, ConversionType, MediaStorageSOPClassUID, Tag_0013_1013 |
| instances_5 | 192.168.100.10 (Ryzen) | 282 944.0 | SeriesDescription, MediaStorageSOPInstanceUID, HighBit, StudyDate, PatientID |
| instances_6 | 192.168.100.14 (i9) | 548 714.0 | ImplementationClassUID, PrivateCreatorID, SOPClassUID, InstitutionName, StudyTime |
| instances_7 | 192.168.100.14 (i9) | 444 988.0 | StudyDescription, BitsAllocated, PhotometricInterpretation, TransferSyntaxUID, Columns, Tag_0013_1010 |
| instances_8 | 192.168.100.10 (Ryzen) | 64 172.0 | SpecificCharacterSet, BitsStored, Rows, StudyID, RescaleSlope |
| instances_9 (multimedia, agregado) | 192.168.100.10 (Ryzen) | 249 097 428.0 | **PixelData** |

(Todos incluyen además `_id`.) **4 fragmentos quedan en la i9** (1, 4, 6,
7) y **5 en la Ryzen** (2, 3, 5, 8, 9 — incluido el de `PixelData`).

## 2. Comparación con los 8 patrones de `run_seed20261127.json`

Correspondencia **exacta**, patrón por patrón: cada uno de los 8
`queryPatterns` del sitio correcto terminó siendo, atributo por atributo,
el mismo conjunto de un fragmento del esquema (el motor de afinidad de
XAMANA, trabajando sobre un log cuyos `find`/`update` ya proyectan/setean
siempre uno de estos 8 patrones completos, no tiene manera de separarlos
ni de mezclarlos con atributos de otro patrón):

| Patrón (`run_seed20261127.json`) | Fragmento | Coincide |
|---|---|---|
| i9 #1: InstanceNumber, SamplesPerPixel, BodyPartExamined, FrameOfReferenceUID, Modality | instances_1 | Idéntico |
| i9 #2: Columns, PhotometricInterpretation, Tag_0013_1010, TransferSyntaxUID, BitsAllocated, StudyDescription | instances_7 | Idéntico |
| i9 #3: MediaStorageSOPClassUID, ConversionType, ImageType, Tag_0013_1013, FileMetaInformationVersion | instances_4 | Idéntico |
| i9 #4: InstitutionName, ImplementationClassUID, StudyTime, SOPClassUID, PrivateCreatorID | instances_6 | Idéntico |
| Ryzen #1: RescaleSlope, Rows, StudyID, BitsStored, SpecificCharacterSet | instances_8 | Idéntico |
| Ryzen #2: SOPInstanceUID, ImageOrientationPatient, SeriesInstanceUID, PatientName, RescaleIntercept, PixelSpacing | instances_2 | Idéntico |
| Ryzen #3: HighBit, StudyDate, MediaStorageSOPInstanceUID, PatientID, SeriesDescription | instances_5 | Idéntico |
| Ryzen #4: PixelRepresentation, **PixelData**, ImplementationVersionName, ImagePositionPatient, StudyInstanceUID | instances_3 + instances_9 | **PixelData se separó** en su propio fragmento (instances_9); los otros 4 atributos del patrón quedaron juntos en instances_3 |

Los **42 atributos de datos** quedan cubiertos exactamente (8 patrones ×
5–6 atributos = 42, sin solapes ni huecos): ninguno quedó "fuera de los
patrones", y el único atributo que un patrón no mantuvo junto al resto de
su propio patrón es `PixelData` — por el fragmento multimedia automático
de la fase 5/parte 2, que siempre lo saca a un fragmento propio.

## 3. Costo centralizado vs. costo del esquema propuesto

(Mismo cálculo que la sección 3.5 del informe de la fase 4: `costo crudo`
de cada atributo, antes del factor de sitio remoto, reescalado contra el
sitio de referencia — `calcularCostos()` en
[EsquemaVerticalMongoCLI.java:164-198](../xamana/src/main/java/org/xamana/cli/EsquemaVerticalMongoCLI.java#L164-L198).)

| | Costo |
|---|---|
| Centralizado (todo en 192.168.100.14) | **251 691 384.0** |
| Esquema propuesto (cada atributo en su sitio) | **126 692 408.0** |
| Ahorro | 124 998 976.0 (**49.7 %**) |

El ahorro, como en fases anteriores, lo explica casi todo `PixelData`
(249 097 428 de los 251 691 384 puntos de costo centralizado son ese único
atributo): se hace local para la Ryzen, que es quien más lo usa.

## 4. Documentos y bytes estimados por fragmento (para estimar la migración)

Los 9 fragmentos son fragmentación **vertical**: los 18 942 documentos de
`pancreas_ct_tcia.instances` aparecen en los 9, solo con un subconjunto de
campos cada uno. Bytes estimados = AS_j de cada atributo del fragmento ×
18 942 documentos (estimación por tamaño declarado, no por tamaño real de
cada documento):

| Fragmento (→ Ryzen) | Documentos | Bytes/doc (AS_j) | Bytes totales estimados |
|---|---|---|---|
| instances_2 | 18 942 | 408 | 7 728 336 |
| instances_3 | 18 942 | 202 | 3 826 284 |
| instances_5 | 18 942 | 274 | 5 190 108 |
| instances_8 | 18 942 | 124 | 2 348 808 |
| **Subtotal documentos (sin PixelData)** | | | **19 093 536 bytes (~18.2 MiB)** |
| instances_9 (GridFS, `PixelData`) | 18 942 archivos | 525 522 (promedio AS_j) | **9 954 437 724 bytes (~9.27 GiB)** |

**Total estimado a mover hacia la Ryzen: ~9.27 GiB** (prácticamente todo
es GridFS; los 4 fragmentos de documentos puros suman apenas ~18 MiB).

Esta es una estimación por el AS_j declarado (promedio/fijo), no por el
tamaño real de cada archivo DICOM — los archivos reales de `PixelData`
varían bastante en tamaño entre sí, así que el total real de GridFS podría
diferir de este estimado (en la fase 4/7, el total real medido de GridFS
para 200 documentos fue 105 101 762 bytes, es decir 525 509 bytes/archivo
en promedio — casi idéntico al AS_j de 525 522 usado aquí, lo que da
confianza en que la estimación para los 18 942 documentos completos es
razonable).

**Estimación de duración**: no corrí la migración real en esta fase (el
usuario pidió explícitamente no ejecutar `aplicar=true`), así que no hay
una medición de throughput de red entre la i9 y la Ryzen para extrapolar
con precisión. Como referencia de orden de magnitud: en la fase 7, copiar
200 archivos / 105 101 762 bytes de GridFS **dentro de la misma máquina**
(sin ir por red) tardó 989.6 ms (~106 MiB/s). Si la red real entre la i9 y
la Ryzen sostuviera ese mismo throughput (optimista, porque ahí no hay
salto de red), copiar ~9.27 GiB tomaría del orden de **~90 segundos**; a
una velocidad de red más realista (p. ej. 1 Gbps ≈ 119 MiB/s en el mejor
caso, o bastante menos con el overhead real de MongoDB/GridFS), lo
razonable es esperar **entre 1 y varios minutos**. No puedo dar un número
más preciso sin medirlo.

---

Esto cierra el Paso 3a de la fase 9; me detengo aquí como pidió el
usuario. **No se ejecutó `aplicar=true`** en ningún momento.
