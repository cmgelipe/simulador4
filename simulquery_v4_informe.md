# Informe FASE 1 — SimulQUERY v4 (solo lectura)

## 1. Localización de repositorios

| Proyecto | Ruta | Rama | Último commit |
|---|---|---|---|
| SimulQUERY v4 (`simulador_v4`) | `C:\Users\cmgel\Documents\NetBeansProjects\simulador_v4` | `Felipe` (sincronizada con `origin/Felipe`) | `f02ab55` 2026-11-27 "Actualización del proyecto" |
| XAMANA | `C:\Users\cmgel\Documents\NetBeansProjects\xamana` | `master` (sincronizada con `origin/master`) | `fe8845a` 2026-11-20 "Corrección de la consideración de varios sitios diferentes en sus credenciales" |

Ambos repos están limpios (`git status` sin cambios pendientes).

`git log -15` de `simulador_v4`:
```
f02ab55 2026-11-27 Actualización del proyecto
3c116b8 2026-11-09 Corrección visual
6889a77 2026-11-09 Cambio entero a jakarta
062fb95 2026-11-09 uso de servidores
0874ecb 2026-11-09 Ignorar carpeta nbproject
4434ad4 2026-11-06 Generador de ids en el insert como ya se llevaba en el update, sin repetir id presente en colección / Proporción desigual para generar las consultas y no uniforme
2120578 2026-11-06 Cambio en Update para que los valores asignados nuevos sean sinteticos y no repetitivos corrección en la parte de la detección de comillas uuid real por operación durationMillis, numYields y reslen se generan aleatorios dentro de rangos
c343174 2026-11-06 Corrección de bloques repetitivos de cada tipo de operación
d33f2f7 2026-11-06 Agregar desconexiones de mongo Agregado de tipos faltantes en traductor tipo dato Definición de un tope para intentos para buscar un documento Nueva forma para tratar los objectID
cb729e3 2026-11-06 Reestructuración del proyecto para separar las responsabilidades de cada clase de manera adecuada
0cb63c4 2026-11-06 Renombramiento
ed73fac 2026-11-06 Restructuración a maven
4cbd72b 2023-05-22 evitados
c2cf562 2023-01-28 híbrida v1.9 (mongodb)
439c9a4 2022-09-13 Corrección a la nueva versión de mongodb
```

`git log -15` de `xamana`:
```
fe8845a 2026-11-20 Corrección de la consideración de varios sitios diferentes en sus credenciales
dbf2c8d 2026-11-20 Conversión a proyecto maven
7e4951f 2026-11-20 Consideración de credenciales diferentes entre sitios para acceder a la base de datos
1bd0bca 2025-03-07 Actualización del script sql para la base de datos
ac79808 2023-12-11 Atributo multimedia en híbrida no CBIR
91c8ba9 2023-12-06 Traslape de predicados híbrido
8a8af6f 2023-09-07 xamana afinidad
65108a0 2023-08-24 xamana: Traslape de predicados horizontales v2
df18072 2023-06-27 xamana: validar que esten todos los atributos en el esquema
8ea21e5 2023-06-25 xamana: eliminar y agregar nuevos fragmentos
78e49b4 2023-06-20 modificación de esquema por parte del usuario
ef74292 2023-06-16 correcciones 15 junio 2023
848b01b 2023-06-11 nombres de fragmentos
66c6f9e 2023-06-11 token híbrido
ed61ccf 2023-06-11 token horizontal
```

El archivo central del generador de carga MongoDB es
[GeneradorLogMongoDB.java](../simulador_v4/src/main/java/com/simulador/simulacion/GeneradorLogMongoDB.java),
invocado desde [BD.java](../simulador_v4/src/main/java/com/simulador/modelo/BD.java) (método `generar`, línea ~92).
El parser de costos de XAMANA es
[HMongo.java](../xamana/src/main/java/org/xamana/hMongo/HMongo.java).

---

## 2. Cómo v4 genera una carga para MongoDB

### a) Reparto de operaciones entre sitios y commit `4434ad4`

El reparto ocurre en `GeneradorLogMongoDB.generar()` (líneas 32–56) y en el método
`distribuirOperaciones(int nSitios, int totalOperaciones)` (líneas 337–358).

Antes de `4434ad4`, cada sitio recibía siempre exactamente `nConsultas` operaciones
(bucle `for (int i = 0; i < nConsultas; i++)`). El commit introdujo
`distribuirOperaciones`, que reparte un total fijo `nConsultas` entre los `nSitios`
usando la técnica "stars and bars": elige `nSitios-1` cortes aleatorios en
`[0, nConsultas]`, los ordena, y la distancia entre cortes consecutivos es el
tamaño asignado a cada sitio (línea 51: `int[] operacionesPorSitio = distribuirOperaciones(nSitios, nConsultas);`,
usado en el bucle externo en la línea 56: `for (int i = 0; i < operacionesPorSitio[j]; i++)`).

**La desigualdad introducida es ÚNICAMENTE de volumen de operaciones por sitio.**
No afecta qué atributos usa cada sitio: dentro del bucle por sitio (línea 52 `for (int j = 0; j < nSitios; j++)`),
la selección del atributo (línea 58: `int numeroA = (int) (Math.random() * atributos.size());`)
usa siempre la misma lista `atributos` (obtenida una sola vez en la línea 39, común a
todos los sitios) y el mismo `Math.random()` uniforme. No hay partición ni afinidad
de atributos por sitio: cualquier sitio puede terminar usando cualquier atributo,
solo cambia cuántas operaciones en total le tocan a cada sitio.

### b) Elección de tipo de operación, proyección, atributo, predicado y valores

Todo ocurre dentro del mismo bucle de `generar()` (líneas 56–192):

- **Tipo de operación** (línea 83–101): se construye `c_operacion0` a partir del
  array `arr` recibido como parámetro (contiene combinaciones de los caracteres
  `a`,`b`,`c`,`d` que vienen de la UI vía `arrOPERACIONES` en
  [SimuladorBean.java](../simulador_v4/src/main/java/com/simulador/web/SimuladorBean.java) línea 73):
  `"a"→find`, `"b"→update`, `"c"→delete`, `"d"→insert`. Se elige una al azar
  uniformemente con `c_operacion0.get((int) (Math.random() * c_operacion0.size()))` (línea 101).
- **Proyección** (método `atributosProjectionMongoDB`, líneas 212–231): se baraja
  la lista de atributos (`Collections.shuffle`) y se toma una cantidad aleatoria
  `nAtributos = (int)(Math.random()*arr.size())+1` de los primeros atributos
  barajados, proyectándolos con `"campo":1`. El tamaño de la proyección varía
  entre 1 y el total de atributos; los atributos elegidos también son aleatorios.
- **Atributo del predicado** (línea 58–59): `numeroA` aleatorio uniforme sobre
  todos los atributos disponibles (ya filtrados por `evitados`, línea 41).
- **Operador del predicado** (líneas 60–81, 100): depende del tipo traducido por
  `TraductorTipoDato.traducir(...)`. Para tipos "igualdad-solamente" (string,
  ObjectId, array) solo se permiten `$ne`/`$eq`; para tipos numéricos/fecha se
  permiten además `$lt`,`$gt`,`$lte`,`$gte`. Se elige uno al azar uniforme.
- **Valor del predicado** (líneas 102–160): se muestrean dos documentos reales al
  azar que tengan el campo poblado (`muestraDocumentoConCampo`, líneas 397–404,
  usa `$match`+`$sample` en el servidor) y se extrae el valor del campo elegido
  de cada uno (`valorString1`, `valorString2`), con manejo especial para
  `OBJECTID`, `DOUBLE` y `ARRAY` (para arrays de subdocumentos, además elige al
  azar un elemento interno, líneas 121–156).
- **Valores de insert/update** (líneas 161–176, método `generarValorNuevoSintetico`
  líneas 366–377): desde `4434ad4` (para insert) y desde el commit previo `2120578`
  (para update), el valor final que se inserta/asigna **no** es el valor muestreado
  de un documento real sino un valor sintético generado (`UUID` para strings,
  entero aleatorio 1–25 para numéricos, fecha actual para fechas, `new ObjectId()`
  para ObjectId) — esto evita duplicar un valor real existente. Para arrays (tipo 5)
  se conserva el valor muestreado del documento real.

### c) Tipo de comando Mongo, multiplicidad y `limit`

El generador no distingue entre `findOne/find`, `updateOne/updateMany` ni
`deleteOne/deleteMany` como llamadas de API: escribe directamente el **comando
Mongo de bajo nivel** que vería el log de `mongod`:

- `find`: comando `{"find":tabla,"filter":{...},"projection":{...}}`
  (`construirLogFind`, líneas 238–254). No incluye el campo `"limit"` en absoluto
  → equivalente a un `find()` sin límite (el campo `"nreturned":1870` es una
  constante fija, no depende del resultado real).
- `update`: comando `{"update":tabla,"updates":[{"q":...,"u":{"$set":{...}},"multi":true}]}`
  (`construirLogUpdate`, líneas 262–283). **Siempre** `"multi":true`, es decir,
  siempre se comporta como `updateMany`, nunca como `updateOne`.
- `delete`: comando `{"delete":tabla,"deletes":[{"q":...,"limit":0}]}`
  (`construirLogDelete`, líneas 289–306). `"limit":0` en el protocolo de Mongo
  significa "sin límite" (equivalente a `deleteMany`), nunca `"limit":1`
  (`deleteOne`).
- `insert`: comando `{"insert":tabla,"documents":[{...}]}` (`construirLogInsert`,
  líneas 311–328), un solo documento por operación.

### d) Formato de cada línea de log y parser de XAMANA

Las cuatro líneas usan el mismo formato de log estructurado JSON de `mongod`
(`t`, `s`, `c`, `id`, `ctx`, `msg`, `attr`), que es el formato que `mongod` usa
desde la versión 4.4 en adelante (sigue vigente, sin cambios de esquema, en
MongoDB 8.0.4).

Ejemplo de `find` (`construirLogFind`):
```json
{"t":{"$date":"2026-11-27T10:15:22.123000000000000000000000000Z\t"},"s":"I",  "c":"COMMAND",  "id":4821, "ctx":"conn1","msg":"Slow query","attr":{"type":"command","ns":"pancreas_ct_tcia.instances","appName":"mongosh 1.1.9","command":{"find":"instances","filter":{"Rows": {$gt:512} },"projection":{"Columns":1}},"lsid":{"id":{"$uuid":"..."}},"$db":"pancreas_ct_tcia"},"planSummary":"COLLSCAN","keysExamined":0,"docsExamined":77,"cursorExhausted":true,"numYields":1,"nreturned":1870,"queryHash":"4C06B3EF","planCacheKey":"4FDA4125","reslen":3210,"locks":{...},"storage":{...},"remote":"133.201.4.9:6123","protocol":"op_msg","durationMillis":42}}
```
(formato análogo para `update`/`delete`/`insert`, ver líneas 262–328).

Dos lectores distintos de XAMANA tocan este log:

1. **`LogReaderMongoDB`**
   ([LogReaderMongoDB.java](../xamana/src/main/java/org/xamana/log/LogReaderMongoDB.java),
   líneas 26–39): solo filtra las líneas que contienen `database+"."+table` y les
   quita las comillas (`replaceAll("\"","")`). No calcula costos; aparentemente se
   usa solo para listar/mostrar operaciones, no para el cálculo de fragmentación.
2. **`HMongo.crearEsquema()`**
   ([HMongo.java](../xamana/src/main/java/org/xamana/hMongo/HMongo.java),
   líneas 48–241): este es el verdadero motor de costos. Vuelve a leer el archivo
   de log línea por línea (**sin** pasar por `LogReaderMongoDB`, por lo que espera
   las comillas originales) y para cada línea que contiene `"command"` y el nombre
   de tabla:
   - Parsea con `org.json.JSONObject` los campos `"c"` (debe ser `"command"`,
     línea 60/74), `"attr"` → `"command"` → sub-objeto con `"find"`/`"update"`/
     `"delete"`/`"insert"` (método `VAO`, líneas 243–259, asigna peso 1=find,
     2=delete/insert, 3=update) y `"remote"` (línea 76–77: toma solo la parte IP,
     antes de los `:`, descartando el puerto).
   - Extrae el predicado (`filter` para find, `q` para update/delete, `documents`
     para insert) con `where_statement` (líneas 261–308).
   - Calcula el costo de cada operación como
     `ValorAsignadoOperacion * factorLocalidad * nTuplas(predicado)`
     (líneas 99–103), donde `factorLocalidad` es 1 si la IP remota coincide con
     `oBD.getDirbd()` (sitio local) o 2 en caso contrario, y `nTuplas` ejecuta
     `countDocuments(predicado)` contra la colección real.
   - **Campos que XAMANA NO usa en absoluto para el costo**: `durationMillis`,
     `reslen`, `numYields`, `keysExamined`, `docsExamined`, `queryHash`,
     `planCacheKey`, `locks`, `storage`, `protocol`, `appName`, `t`/fecha,
     `lsid`. Todos estos solo dan "realismo" visual al log pero son ignorados
     por el parser de costos.

**Compatibilidad con el log real de MongoDB 8.0.4**: la estructura JSON
(`t`,`s`,`c`,`id`,`ctx`,`msg`,`attr.*`) coincide con el esquema que `mongod`
8.0.4 sigue emitiendo para "Slow query" (componente `COMMAND`), por lo que
`HMongo` puede parsear sin problema tanto el log simulado como un log real
de 8.0.4 con el mismo esquema de campos. Hay, sin embargo, dos diferencias de
contenido (no de formato) a tener en cuenta:
- El campo `"id"` en un log real de `mongod` es un **código numérico fijo de
  mensaje** (p. ej. `51803` para "Slow query"), igual en todas las líneas de
  ese tipo. En el simulador, `"id"` recibe el valor de `pid`
  (línea 54 de `GeneradorLogMongoDB`: `String pid = ""+(int)((Math.random()*8001)+1000);`),
  un número aleatorio por sitio que imita más un PID de proceso que un código
  de mensaje. XAMANA no lee este campo, así que esto no rompe el parser, pero
  no es representativo de un log real.
- `"remote"` en el simulador es una IP completamente aleatoria por sitio
  (línea 53), sin relación con la IP configurada como sitio local (`dirbd`,
  por defecto `"127.0.0.1:27017"`, ver `BD.java` línea 228). Como `HMongo`
  compara solo la IP (sin puerto) contra `getDirbd()` (que **incluye** el
  puerto, p. ej. `"127.0.0.1:27017"`), esa comparación de igualdad
  (línea 101 de `HMongo.java`) nunca puede dar verdadero con los datos que
  hoy produce el simulador: **toda operación simulada se clasifica como
  remota (factor de costo 2), nunca como local**, independientemente de
  qué IP le haya tocado al azar al "sitio 1".

### e) Configuración de IPs de sitios y semilla aleatoria

- La IP del **sitio local/base** (`dirbd`) se configura manualmente por el
  usuario en la UI y se guarda en `BD.java`; el valor por defecto es
  `"127.0.0.1:27017"` (línea 228 de `BD.java`, método `precargarMongoDB`).
- Las IPs de los **sitios remotos simulados en el log** no se configuran: se
  generan aleatoriamente en cada ejecución, una por sitio, con
  `Math.random()*255` por octeto y un puerto aleatorio de 2–3 dígitos
  (`GeneradorLogMongoDB.java` línea 53). No hay forma de fijar de antemano
  qué IP tendrá cada sitio ni de que coincida con una IP real.
- **No existe ninguna semilla aleatoria** en todo el proyecto: se usa
  `Math.random()` (o `UUID.randomUUID()`) directamente en más de una docena de
  puntos de `GeneradorLogMongoDB.java` y `GeneradorLogUtil.java`, sin ningún
  `new Random(seed)`. Cada ejecución produce un log distinto e irrepetible.

---

## 3. Análisis de `pancreas_ct_tcia.instances` (MongoDB local, solo lectura)

Total de documentos: **18 942**. Se detectaron **42 atributos de primer nivel**
(excluyendo `_id`), igual a lo indicado en la solicitud. `PixelData` es,
efectivamente, un `ObjectId` (referencia a un archivo en el bucket GridFS `fs`).

| Atributo | Nº valores distintos | Tamaño de la clase más grande |
|---|---|---|
| FileMetaInformationVersion | 1 | 18 942 |
| MediaStorageSOPClassUID | 1 | 18 942 |
| MediaStorageSOPInstanceUID | 18 942 | 1 |
| TransferSyntaxUID | 1 | 18 942 |
| ImplementationClassUID | 1 | 18 942 |
| ImplementationVersionName | 1 | 18 942 |
| SpecificCharacterSet | 1 | 18 942 |
| ImageType | 1 | 18 942 |
| SOPClassUID | 1 | 18 942 |
| SOPInstanceUID | 18 942 | 1 |
| StudyDate | 1 | 18 942 |
| StudyTime | 18 942 | 1 |
| Modality | 1 | 18 942 |
| ConversionType | 1 | 18 942 |
| InstitutionName | 1 | 18 942 |
| StudyDescription | 1 | 18 942 |
| SeriesDescription | 1 | 18 942 |
| PatientName | 80 | 466 |
| PatientID | 80 | 466 |
| PrivateCreatorID | 1 | 18 942 |
| Tag_0013_1010 | 1 | 18 942 |
| Tag_0013_1013 | 1 | 18 942 |
| BodyPartExamined | 1 | 18 942 |
| StudyInstanceUID | 80 | 466 |
| SeriesInstanceUID | 80 | 466 |
| StudyID | 80 | 466 |
| InstanceNumber | 466 | 80 |
| ImagePositionPatient | 882 | 80 |
| ImageOrientationPatient | 1 | 18 942 |
| FrameOfReferenceUID | 80 | 466 |
| SamplesPerPixel | 1 | 18 942 |
| PhotometricInterpretation | 1 | 18 942 |
| Rows | 1 | 18 942 |
| Columns | 1 | 18 942 |
| PixelSpacing | 21 | 2 967 |
| BitsAllocated | 1 | 18 942 |
| BitsStored | 1 | 18 942 |
| HighBit | 1 | 18 942 |
| PixelRepresentation | 1 | 18 942 |
| RescaleIntercept | 1 | 18 942 |
| RescaleSlope | 1 | 18 942 |
| PixelData | 18 942 | 1 |

Observaciones:
- 24 de los 42 atributos tienen **un único valor** en toda la colección (son
  metadatos técnicos/constantes del dataset TCIA: `Modality`, `Rows`,
  `Columns`, `BitsAllocated`, etc.). Un predicado de igualdad/desigualdad sobre
  cualquiera de ellos es degenerado (siempre verdadero o siempre falso para
  toda la colección).
- `PatientID`/`PatientName`/`StudyInstanceUID`/`SeriesInstanceUID`/`StudyID`/
  `FrameOfReferenceUID` comparten la misma cardinalidad (80 valores, clase
  máxima 466 documentos) porque identifican al mismo nivel de granularidad: 80
  pacientes/estudios distintos en el dataset.
- `InstanceNumber` (466 valores, clase máxima 80) e `ImagePositionPatient` (882
  valores, clase máxima 80) varían por corte/slice dentro de cada estudio.
- `PixelSpacing` solo toma 21 valores distintos en toda la colección (resolución
  física del escáner, compartida por series completas).
- `MediaStorageSOPInstanceUID`, `SOPInstanceUID`, `StudyTime` y `PixelData` son
  prácticamente únicos por documento (18 942 valores distintos, clase máxima 1),
  como es de esperar de identificadores/timestamps por instancia.

---

**No se realizó ninguna modificación, compilación ni commit en esta fase.**
Este informe está a la espera de la especificación aprobada para iniciar la
Fase 2.
