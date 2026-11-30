# Informe FASE 2b — SimulQUERY v5 / XAMANA

Seguí en las ramas de la fase anterior, sin push:

- `xamana` → rama `experimento-pancreas`, commits `3adc2e7` (fase 2) +
  `ea79858` (esta fase).
- `simulador_v4` → rama `v5`, sin cambios nuevos en esta fase (Parte B es
  solo lectura de un archivo ya generado; Parte C es solo lectura de
  xamana).

---

## PARTE A — XAMANA, ruta vertical de MongoDB (`VerticalBD.java`)

### A.1 Antigüedad de las comparaciones (líneas 584, 689, 862, antes de tocar nada)

```
$ git blame -L 584,584 src/main/java/org/xamana/vertical/VerticalBD.java
3a08cba8 ... (pipe 2022-04-05 12:39:45 -0500 584) if (this.oBD.getDirbd().compareTo(ipLinea) != 0) {
  → commit 3a08cba8bdb61d671a82ffaea8e2bda1d09fa893, "Corrección vertical cbir (conclusión)"
    (git blame la rastrea hasta el archivo anterior src/java/org/xamana/verticalCBIR/log/archivos.java)

$ git blame -L 689,689 src/main/java/org/xamana/vertical/VerticalBD.java
21a4c38f ... (pipe 2023-04-14 16:14:10 -0500 689) if (this.oBD.getDirbd().compareTo(ipLinea) != 0) {
  → commit 21a4c38f68940d3541c4d8a7e335ad100892d1de, "Mezcla CBIR y no CBIR en vertical MongoDB"

$ git blame -L 862,862 src/main/java/org/xamana/vertical/VerticalBD.java
65108a04 ... (pipe 2023-08-24 14:55:25 -0500 862) if (this.oBD.getDirbd().compareTo(ipLinea) != 0) {
  → commit 65108a042be01f701ba6d2b1294c38f4401ab8e8, "xamana: Traslape de predicados horizontales v2"
```

Es decir: la comparación de la línea 584 existe desde **5 de abril de
2022** (en un archivo anterior, `verticalCBIR/log/archivos.java`, cuyo
contenido se trasladó a `VerticalBD.java`); la de la línea 689 desde
**14 de abril de 2023** (al fusionarse las rutas CBIR y no-CBIR del
vertical de Mongo en un solo método `costoxSitioMongoV2`); la de la
línea 862 desde **24 de agosto de 2023** (`costoxSitioMongoV3`). Las
tres son, por tanto, anteriores incluso a la corrección que hice en
`HMongo.java` en la fase 2, y más antiguas que el propio `HMongo.java`
(creado el 31-ene-2023) en el caso de la línea 584.

### A.2 Corrección de las tres comparaciones

Igual lógica que `HMongo.soloIp()`: se agregó un método privado
`soloIp(String)` en
[VerticalBD.java](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java)
(cerca de `incidencias`) y se usó en las tres comparaciones:

```java
private String soloIp(String direccion) {
    if (direccion == null) {
        return "";
    }
    int i = direccion.indexOf(":");
    return (i >= 0) ? direccion.substring(0, i) : direccion;
}
```

- `costoxSitioMongo`: `if (this.soloIp(this.oBD.getDirbd()).compareTo(ipLinea) != 0) {`
- `costoxSitioMongoV2`: misma línea.
- `costoxSitioMongoV3`: misma línea.

No se cambió nada más de esos tres métodos salvo lo pedido en A.3.

### A.3 Detección de atributos por llave JSON completa

Se agregó, junto a `soloIp`, el método:

```java
private boolean contieneAtributoComoLlave(String actual, String nombre) {
    return actual.toLowerCase().contains("\"" + nombre.toLowerCase() + "\"");
}
```

Y se usó para remplazar `actual.toLowerCase().contains(nombre.toLowerCase())`
en **cinco** sitios — los tres que pediste explícitamente más dos que
encontré con el mismo patrón al revisar "cualquier otro método [de Mongo]
que detecte atributos por coincidencia de texto":

| Método | Línea (antes del cambio) | Qué detecta |
|---|---|---|
| `costoxSitioMongo` | 592 | atributos de `listaAtr` en la línea de log |
| `costoxSitioMongoV2` | 695 | atributos de `oBD.getTabla().getAtributos()` |
| `costoxSitioMongoV3` | 868 | igual, además alimenta `initMatrizAfinidad` |
| `esquemaVerticalMongo` | 1440 (ahora 1466 tras agregar los helpers) | igual, para el costo por atributo×sitio |
| `costoEsquemaVerticalMongoDB` | 1614 y 1643 (ahora 1640 y 1669) | determina `nJoins` y acumula `costoEsquema` |

No toqué las líneas 1206 y 1334 (mismo patrón, pero son la ruta MySQL/
PostgreSQL de `VerticalBD` — usan `ipTraduccion`/`" join "`, no el log de
Mongo — fuera del alcance que pediste).

### A.4 Prueba: conteo de detecciones antes/después, por atributo

Como ejecutar `costoxSitioMongoV2/V3` tal cual requiere toda la
maquinaria de JSF/PrimeFaces (`UploadedFiles`, el bean `bd` con tabla y
atributos cargados, conexión a cada sitio) que no tiene sentido simular
aquí, extraje el predicado de detección exacto de esos métodos (la
condición booleana, antes y después del cambio de A.3) y lo corrí línea
por línea sobre el log real `mongod_seed20261127.log` (10 000 líneas,
generado en la fase 2) para los 42 atributos. Resultado completo:

| Atributo | Antes | Después | Atributo | Antes | Después |
|---|---|---|---|---|---|
| BitsAllocated | 621 | 621 | PatientID | 346 | 346 |
| BitsStored | 340 | 340 | PatientName | 314 | 314 |
| BodyPartExamined | 701 | 701 | PhotometricInterpretation | 221 | 221 |
| Columns | 216 | 216 | PixelData | 117 | 117 |
| ConversionType | 223 | 223 | PixelRepresentation | 206 | 206 |
| FileMetaInformationVersion | 207 | 207 | PixelSpacing | 317 | 317 |
| FrameOfReferenceUID | 647 | 647 | PrivateCreatorID | 677 | 677 |
| HighBit | 225 | 225 | RescaleIntercept | 330 | 330 |
| ImageOrientationPatient | 201 | 201 | RescaleSlope | 328 | 328 |
| ImagePositionPatient | 321 | 321 | Rows | 308 | 308 |
| ImageType | 633 | 633 | **SOPClassUID** | **1240** | **685** |
| ImplementationClassUID | 658 | 658 | **SOPInstanceUID** | **5223** | **2703** |
| ImplementationVersionName | 338 | 338 | SamplesPerPixel | 647 | 647 |
| InstanceNumber | 683 | 683 | SeriesDescription | 341 | 341 |
| InstitutionName | 236 | 236 | SeriesInstanceUID | 331 | 331 |
| MediaStorageSOPClassUID | 627 | 627 | SpecificCharacterSet | 232 | 232 |
| MediaStorageSOPInstanceUID | 2684 | 2684 | StudyDate | 202 | 202 |
| Modality | 208 | 208 | StudyDescription | 660 | 660 |
| | | | StudyID | 205 | 205 |
| | | | StudyInstanceUID | 196 | 196 |
| | | | StudyTime | 2901 | 2901 |
| | | | Tag_0013_1010 | 212 | 212 |
| | | | Tag_0013_1013 | 648 | 648 |
| | | | TransferSyntaxUID | 658 | 658 |

Solo cambian, como se esperaba, los dos casos que describiste:
**`SOPClassUID`** (1240→685, porque `MediaStorageSOPClassUID` lo
contenía como subcadena) y **`SOPInstanceUID`** (5223→2703, por
`MediaStorageSOPInstanceUID`). Los otros 40 atributos no cambian.

### A.5 Comparación con `attributeFrequencyPerSite` de `run_seed20261127.json`

Suma de `attributeFrequencyPerSite.i9 + attributeFrequencyPerSite.Ryzen`
por atributo, comparada contra la columna "Después":

- **39 de 42 atributos coinciden exactamente** con el conteo "Después"
  (por ejemplo `BitsAllocated` 621=621, `PixelData` 117=117,
  `SOPClassUID` 685=685).
- **3 no coinciden, y la diferencia tiene una explicación exacta**: son
  justo los tres `predicateAttributes` (los únicos que pueden aparecer
  dos veces como llave JSON en una misma línea de log, una vez en
  `filter` y otra en `projection`, cuando un `find` elige por
  casualidad como atributo de proyección el mismo atributo que ya usó
  como predicado — algo que v5 no excluye, a diferencia del `$set` de
  `update`):

| Atributo | Después (nº de líneas que lo contienen) | run.json (nº de usos) | Diferencia | `find` donde el predicado también cayó en la proyección |
|---|---|---|---|---|
| MediaStorageSOPInstanceUID | 2684 | 2740 | 56 | 56 |
| SOPInstanceUID | 2703 | 2783 | 80 | 80 |
| StudyTime | 2901 | 3036 | 135 | 135 |

Verifiqué la última columna contando directamente en
`operations_seed20261127.jsonl` los `find` cuyo atributo de `filter`
también aparece como llave de `projection`: 56/80/135 — coincide
exactamente con la diferencia. Es decir, la diferencia no es un error
de la detección por llave JSON (que de hecho ya es más precisa que
antes); es que "Después" cuenta **líneas** de log que contienen la
llave al menos una vez, mientras que `attributeFrequencyPerSite` cuenta
**usos** (y en esos 271 `find`, el atributo se usa dos veces en la
misma línea).

### A.6 Compilación y commit

```
mvn -o compile   → BUILD SUCCESS
```

Commit `ea79858` en `experimento-pancreas`: *"VerticalBD Mongo: comparar
solo IP y detectar atributos por llave JSON"*.

---

## PARTE B — SimulQUERY v5 (solo reporte, de `run_seed20261127.json`)

**Operaciones por sitio:**

| Sitio | Operaciones |
|---|---|
| i9 | 7 985 |
| Ryzen | 2 015 |
| **Total** | **10 000** |

**Operaciones por sitio y tipo:**

| Sitio | find | update | delete | insert | Total |
|---|---|---|---|---|---|
| i9 | 2 025 | 2 014 | 1 952 | 1 994 | 7 985 |
| Ryzen | 479 | 527 | 500 | 509 | 2 015 |

**Los 14 atributos preferidos de cada sitio** (`preferredSets`, sin
traslape entre ellos):

- **i9**: BitsAllocated, BodyPartExamined, FrameOfReferenceUID, ImageType,
  ImplementationClassUID, InstanceNumber, MediaStorageSOPClassUID,
  PrivateCreatorID, SOPClassUID, SamplesPerPixel, StudyDescription,
  StudyTime, Tag_0013_1013, TransferSyntaxUID.
- **Ryzen**: BitsStored, ImagePositionPatient, ImplementationVersionName,
  MediaStorageSOPInstanceUID, PatientID, PatientName, **PixelData**,
  PixelSpacing, RescaleIntercept, RescaleSlope, Rows, SOPInstanceUID,
  SeriesDescription, SeriesInstanceUID.

---

## PARTE C — XAMANA: transferencia de fragmentos de MongoDB (solo lectura)

### C.1 Código que materializa el esquema vertical en los sitios

El método vivo para Mongo es
[`bd.crearTablaVerticalMongo(TablaCosto frag)`](../xamana/src/main/java/org/xamana/db/bd.java#L1831)
(líneas 1831–1896), invocado una vez por fragmento desde
[`bd.fragmentarVertical(ArrayList<TablaCosto> es)`](../xamana/src/main/java/org/xamana/db/bd.java#L1474)
(línea 1556: `crearTablaVerticalMongo(ta);`, dentro de un `for (TablaCosto ta : es)`).
(Hay una versión horizontal equivalente, `HMongo.aplicarEsquema()`,
`HMongo.java` líneas 534–571, ya descrita en el informe de la fase 2;
aquí me enfoco en la vertical que pediste.)

- **Credenciales y puerto por sitio** (líneas 1834–1837): `conexionSitio(frag.getSitio())`
  consulta el "registro de sitios" (`sitioDAO.obtenerConexion(direccion)`,
  `bd.java` líneas 74–81) para obtener puerto/usuario/contraseña de ese
  sitio, y construye `AccesoDatosMG(frag.getSitio()+":"+puerto, basedatos, tabla, usuario, password)`
  tanto para el destino como para el origen (que también se resuelve por
  sitio: `conexionSitio(this.getDirbd())`).
- **Creación del fragmento (colección) en su sitio** (línea 1842):
  `dbDestino.createCollection(frag.getNombre())`.
- **Copia de documentos con la proyección de sus atributos**
  (líneas 1848–1854): `Projections.fields(Projections.include(nombresAtt))`
  sobre `docOrigen.find()`, e inserción uno a uno en destino
  (`docDestino.insertOne(resultado.next())`).
- **Eliminación o no de la colección original**: la colección original
  (`docOrigen`, la tabla/colección completa) **nunca se elimina**
  (`.drop()` no aparece en todo el archivo). Pero inmediatamente después
  de crear todos los fragmentos, `fragmentarVertical` (líneas 1574–1585)
  sí hace algo casi tan drástico: por cada atributo de la tabla (excepto
  `_id`) ejecuta
  ```java
  docOrigen.updateMany(new Document(), unset(a.getNombre()));
  ```
  es decir, **vacía todos los campos de todos los documentos de la
  colección original** (deja solo `_id`), sin borrar la colección ni
  los documentos en sí. Esto incluye el campo `PixelData` de la
  colección original.

### C.2 ¿Qué pasa con un atributo ObjectId que referencia GridFS (`PixelData` → bucket `fs`)?

**Se copia solo la referencia.** `crearTablaVerticalMongo` únicamente
proyecta y copia el valor del campo `PixelData` tal cual viene en el
documento (el `ObjectId`); no hay ninguna mención a GridFS en todo el
proyecto (`grep -rn "GridFS\|fs\.files\|fs\.chunks\|GridFSBucket"` sobre
`src/main/java` → **cero resultados**). Las colecciones `fs.files` y
`fs.chunks` del bucket GridFS **nunca se copian ni se tocan**.

Esto, combinado con el hallazgo de C.1, deja la transferencia en un
estado peor de lo que parece a primera vista: después de fragmentar,
(a) el fragmento en el sitio destino tiene un `PixelData` que es un
`ObjectId` que **no tiene ningún archivo correspondiente en el `fs` de
ese sitio** (los archivos GridFS siguen solo en el servidor de origen);
y (b) el documento original en el sitio de origen ya no tiene siquiera
el campo `PixelData` (se le hizo `unset`), aunque los archivos de
`fs.files`/`fs.chunks` del origen siguen ahí, ahora sin ningún documento
de `instances` que los referencie desde esa colección (solo el
fragmento del sitio destino los "referencia", pero con un ID que no
apunta a nada en ese servidor). En ambos sitios, intentar leer la imagen
real a partir de `PixelData` falla.

### C.3 ¿Dónde se registra qué atributo es multimedia?

En el campo booleano `Atributo.multimedia`
([Atributo.java](../xamana/src/main/java/org/xamana/db/Atributo.java)
líneas 19, 87–96: `isMultimedia()`/`setMultimedia()`). Se puebla **a
mano, por el administrador**, no por inspección del esquema real de
Mongo: en
[`VerticalBD.obtenerFragmentosMultimedia()`](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java#L67)
(líneas 67–85) se recibe `arrAM` (lista de cadenas `"descriptor:tipo,multimedia:tipo"`
que el administrador escribe al configurar la fragmentación híbrida/CBIR)
y de ahí se marca `setMultimedia(true)` sobre el segundo atributo de
cada par. En los demás flujos (fragmentación vertical simple, sin CBIR)
simplemente se deja `multimedia=false` por defecto (`BDJB.java:1312`,
`HybridDesign.java:1735`).

**No, desde el código de transferencia no se puede saber que un
atributo multimedia referencia GridFS.** `Atributo` no tiene ningún
campo que diga "este atributo es un ObjectId que apunta a un bucket
GridFS" ni cuál es el nombre de ese bucket — solo `tipo` (p.ej.
"objectId") y el booleano `multimedia`, que son conceptualmente
independientes: `multimedia` lo asigna el administrador para CUALQUIER
motor (en MySQL/PostgreSQL normalmente es una columna `BLOB`/`bytea`,
no existe GridFS ahí) y no se cruza en ningún punto con "es ObjectId" ni
con la existencia de colecciones `<bucket>.files`/`<bucket>.chunks` en
la base. `crearTablaVerticalMongo` ni siquiera lee `Atributo.isMultimedia()`
— solo lo hace el código que inserta el bookkeeping en las tablas
`Fragmento`/`Atributo` de la propia XAMANA (para el campo `isCBIR` y la
columna `multimedia` de esas tablas), no la copia de datos en Mongo.

### C.4 Cambio mínimo propuesto (sin implementar) para transferir también GridFS

1. **Nuevo campo en `Atributo`**: `private String gridfsBucket;` (null
   si no aplica) + getter/setter, igual que `tamanio`. Se puede poblar
   de dos formas, sin que el administrador tenga que adivinarlo:
   - **Automática** (preferida): al inferir el esquema (el mismo punto
     donde hoy se obtiene `tipo`), si el valor de muestra de un
     atributo es un `ObjectId` y la base tiene una colección
     `"<nombre>.files"` para algún nombre candidato (por defecto `"fs"`,
     via `db.listCollectionNames()`), fijar `gridfsBucket = "fs"`.
   - **Manual**: permitir que el administrador la indique si el nombre
     del bucket no es el default `"fs"`.
2. **En `crearTablaVerticalMongo`** (y de forma simétrica en
   `HMongo.aplicarEsquema`, aunque el pedido es para la vertical):
   después del `insertOne` de cada documento del fragmento (línea 1853),
   si `frag.getArrAtri()` contiene algún atributo con `multimedia==true`
   y `gridfsBucket != null`:
   - reunir el conjunto de `ObjectId` distintos de ese atributo entre
     los documentos ya copiados a ese fragmento (se puede hacer sin un
     segundo recorrido, acumulando un `Set<ObjectId>` dentro del mismo
     `while (resultado.hasNext())`);
   - por cada `ObjectId`, con `GridFSBuckets.create(dbOrigen, gridfsBucket)`
     abrir `openDownloadStream(id)` y, con
     `GridFSBuckets.create(dbDestino, gridfsBucket)`, subirlo al destino
     preservando el mismo `_id` (el driver permite indicar el `_id` al
     subir: `uploadFromStream(BsonValue id, String filename, InputStream source, GridFSUploadOptions options)`),
     de modo que la referencia `PixelData` copiada en el fragmento siga
     apuntando a un archivo real en el sitio destino.
3. **Verificación** (antes de considerar el fragmento transferido):
   contar, en origen y destino, cuántos documentos de `<bucket>.files`
   corresponden a los `ObjectId` transferidos y sumar su campo
   `length`; comparar ambos conteos/tamaños y, si no coinciden, marcar
   el fragmento como fallido en vez de darlo por bueno (hoy
   `crearTablaVerticalMongo` no verifica nada: ni siquiera compara el
   número de documentos copiados contra `docOrigen.countDocuments()`).
4. Importante: **no tocar** el `unset` de `fragmentarVertical`
   (C.1) sobre el atributo multimedia hasta confirmar que la copia a
   GridFS en el destino tuvo éxito — hoy ese `unset` se ejecuta
   incondicionalmente justo después del bucle de fragmentos, así que si
   la copia a GridFS llegara a fallar silenciosamente, el dato original
   ya estaría borrado de todas formas. Esto no es parte del "cambio
   mínimo" en sí, pero es una condición necesaria para que valga la pena
   implementarlo.

Esto es solo la propuesta; no se tocó ningún archivo de XAMANA en esta
Parte C.
