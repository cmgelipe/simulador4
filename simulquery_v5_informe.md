# Informe FASE 2 — SimulQUERY v5

Todo el trabajo quedó en ramas nuevas, sin tocar `Felipe` (simulador_v4) ni
`master` (xamana), y sin hacer push.

- `xamana` → rama `experimento-pancreas`, commit `3adc2e7`.
- `simulador_v4` → rama `v5`, commit `e3ceb85` (sobre `Felipe`).

---

## PARTE 1 — ¿Interviene AS_j (tamaño del atributo) en el costo de MongoDB?

**Respuesta corta: en `HMongo.java` (fragmentación horizontal de Mongo) NO
interviene en absoluto; en `VerticalBD.java` (fragmentación vertical de
Mongo) SÍ interviene, con la misma fórmula que usan MySQL/PostgreSQL.**
Como AS_j sí aparece en algún punto del código que procesa MongoDB, no se
cumple la condición de detención de la Parte 1 y se continuó con las
Partes 2 y 3.

### 1.1 En `HMongo.java`: no aparece

Revisé línea por línea `crearEsquema()` y sus métodos auxiliares
(`VAO`, `where_statement`, `nTuplas`,
[HMongo.java](../xamana/src/main/java/org/xamana/hMongo/HMongo.java)
líneas 48–326). El único cálculo de costo es:

```java
// líneas 99-103 y 121-125
double costoOpe = (ipLinea.compareTo(this.oBD.getDirbd()) == 0)
        ? ValorAsignadoOperacion * 1 * tuplas : ValorAsignadoOperacion * 2 * tuplas;
```

`ValorAsignadoOperacion` (peso por tipo de operación) y `tuplas`
(`countDocuments(predicado)`) son los únicos factores. `Atributo.tamanio`
(el campo donde XAMANA guarda el tamaño declarado por el administrador —
`getTamanio()`/`setTamanio()`,
[Atributo.java](../xamana/src/main/java/org/xamana/db/Atributo.java)
líneas 18, 59–68) nunca se lee en `HMongo.java`: confirmado con
`grep -n "getTamanio|tamanio|AS_j" HMongo.java` → cero resultados. Es
decir, el costo que calcula la fragmentación horizontal de Mongo es
`TV_i · JC_i(1 o 2) · RC_i`, **sin el factor Σ AS_j** que describe el
artículo.

### 1.2 En `VerticalBD.java`: sí aparece, para Mongo también

`VerticalBD` tiene métodos específicos para Mongo —
`costoxSitioMongo` (línea 545), `costoxSitioMongoV2` (línea 644) y
`costoxSitioMongoV3` (línea 814), alcanzables desde `bd.java` línea 1973
(`HMongo horizontal = new HMongo(...)`) y desde el flujo de diseño híbrido/
vertical de `bd.java` (líneas 1421/1448, `new VerticalBD(this, files...)`,
y `esquemaVerticalMongo()`/`costoEsquemaVerticalMongoDB()` en
[VerticalBD.java](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java)
líneas 1388 y 1565). Ahí sí se multiplica por el tamaño del atributo,
exactamente como en las rutas de MySQL/PostgreSQL de la misma clase
(`HybridDesign.java` y el resto de `VerticalBD.java` hacen lo mismo:
`ValorAsignadoOperacion * nJoins * Double.parseDouble(a.getTamanio())`).

Ejemplo, `costoxSitioMongo` (líneas 591–594):
```java
for (Atributo a : listaAtr) {
    if (actual.toLowerCase().contains(a.getNombre().toLowerCase())) {
        System.out.println("\tTamaño de atributo " + a.getNombre() + ": " + Double.parseDouble(a.getTamanio()));
        costoOperacion += ValorAsignadoOperacion * nJoins * Double.parseDouble(a.getTamanio());
```
Y en `costoxSitioMongoV2`/`V3` (líneas 702 y 876), igual, además
guardando el costo por atributo y sitio en
`Atributo.getCostoAtributoxSitio()` (declarado en
[Atributo.java](../xamana/src/main/java/org/xamana/db/Atributo.java)
línea 21), que luego alimenta la **matriz de afinidad**
(`initMatrizAfinidad`, invocada en la línea 887 de `VerticalBD.java`,
sección "AFINIDAD" líneas 908–941): la afinidad entre dos atributos se
calcula sumando, por sitio, el costo (ya ponderado por tamaño) de los
atributos que aparecen juntos en la misma operación. Es decir: **AS_j sí
entra en la afinidad**, pero solo a través de la ruta vertical, nunca a
través de la horizontal (`HMongo`).

Fórmula completa que aplica el código (ruta vertical de Mongo,
`costoxSitioMongoV2`/`V3`, que es la que alimenta la matriz de afinidad):
para cada línea del log que sea `"command"` sobre la tabla, por cada
atributo `a` cuyo nombre aparece textualmente en esa línea:
```
costo(a, sitio) += ValorAsignadoOperacion(find=1, delete/insert=2, update=3)
                    × ValorAsignadoOperacion×2 si ipLinea != dirbd (ver nota)
                    × nJoins(=1, centralizada)
                    × AS_j (Atributo.getTamanio())
```
y ese costo se acumula en `Atributo.costoAtributoxSitio.get(sitio)`, que
es justo el Σ AS_j (aquí es solo un AS_j por atributo, ya que la detección
de "qué atributos toca la operación" en `VerticalBD` es por coincidencia
de substring línea a línea, no por una lista explícita de atributos
accedidos) multiplicado por `TV_i` y `RC_i`.

**Nota sobre el mismo bug de IP:puerto**: las líneas 584, 689 y 862 de
`VerticalBD.java` tienen la comparación `this.oBD.getDirbd().compareTo(ipLinea) != 0`
— el mismo problema que corregí en `HMongo.java` en la Parte 2 (ver abajo):
`getDirbd()` puede incluir el puerto mientras que `ipLinea` nunca lo
incluye, así que el factor de localidad de `VerticalBD` para Mongo
también se evalúa siempre como remoto. **No se corrigió** (no estaba en
el alcance que pediste para la Parte 2, que era específicamente
`HMongo.java`); lo reporto aquí para que quede constancia.

---

## PARTE 2 — Corregir el factor local en `HMongo.java`

Rama: `experimento-pancreas` en `xamana`.

### 2.1 Antigüedad del bug (`git log -L` / `git blame`, solo lectura antes de tocar nada)

```
$ git log -L 100,103:src/main/java/org/xamana/hMongo/HMongo.java
commit e5d8b61156adfbb71b7d7d3b8c1ed2c58f15e1eb
Author: pipe <pipe@DESKTOP-9G71E8R>
Date:   Tue Jan 31 16:31:27 2023 -0600

    horizontal mongo

+    double costoOpe = (ipLinea.compareTo(this.oBD.getDirbd()) == 0)
+            ? ValorAsignadoOperacion * 1 * tuplas : ValorAsignadoOperacion * 2 * tuplas;
```

La comparación existe **desde el commit `e5d8b61`** ("horizontal mongo"),
**31 de enero de 2023**, que es el commit que creó `HMongo.java` por
primera vez. Un commit posterior (`cd03f03`, "Aplicación horizontal mongo
v2", 23 de febrero de 2023) solo añadió una línea de registro al lado
(`item.add("" + tuplas);`) sin tocar la comparación. El bug tiene, por lo
tanto, casi 3 años (desde antes incluso de que existiera
`precargarMongoDB()` en `simulador_v4`, que es la que hoy produce un
`dirbd` con puerto).

### 2.2 Corrección

[HMongo.java](../xamana/src/main/java/org/xamana/hMongo/HMongo.java),
líneas 101 y 124 (dos bloques casi idénticos, uno para el caso con
operador explícito y otro sin él): se añadió un método `soloIp(String)`
(líneas 243–256 tras la edición) que recorta el puerto de una dirección
si lo tiene, y se usa en ambas comparaciones:

```java
double costoOpe = (ipLinea.compareTo(this.soloIp(this.oBD.getDirbd())) == 0)
        ? ValorAsignadoOperacion * 1 * tuplas : ValorAsignadoOperacion * 2 * tuplas;
```

`ipLinea` ya venía sin puerto (se recorta en la línea 77:
`remote.substring(0, remote.indexOf(":"))`); ahora `getDirbd()` se
normaliza del mismo modo antes de comparar, así que una operación cuyo
sitio remoto coincide con la IP del sitio local (`dirbd`) sí se reconoce
como local (factor 1) en vez de contarse siempre como remota (factor 2).

### 2.3 ¿Mismo problema en los lectores de otros gestores?

- **MySQL/PostgreSQL** (`VerticalBD.java` líneas 155, 367, 1171, 1299,
  que parsean el log general de MySQL con el formato `Connect\t...`):
  **no tienen el mismo problema**. Ahí `ipTraduccion` también es una IP
  sin puerto (se obtiene de parsear la línea `Connect`, normalizando
  `localhost`/`::1` a `"127.0.0.1"`, líneas 133–137), y en el flujo de
  `simulador_v4`/`bd.java` el campo `dirbd` para esos gestores nunca se
  precarga con puerto incluido (solo `precargarMongoDB()` en
  [BD.java](../simulador_v4/src/main/java/com/simulador/modelo/BD.java)
  línea 228 hace `dirbd = "127.0.0.1:27017"`; de hecho `bd.java` de
  XAMANA usa su propio `getDirbd()` sin puerto en otros puntos, por
  ejemplo línea 1576: `this.getDirbd() + ":" + conexionOrigen.getPuerto()`).
  Por eso esos dos lados de la comparación sí son consistentes.
- **Mongo vertical** (`VerticalBD.java` líneas 584, 689, 862): como se
  explicó en la Parte 1, **sí tiene el mismo problema** (compara
  `dirbd` con puerto contra una IP sin puerto). No se corrigió, solo se
  reporta, igual que para MySQL/PostgreSQL.

No se tocó ningún archivo de MySQL/PostgreSQL ni `VerticalBD.java`.

### 2.4 Compilación y commit

```
mvn -o compile   → BUILD SUCCESS
```

Commit `3adc2e7` en la rama `experimento-pancreas`:
*"Corregir comparación de sitio local en HMongo: usar solo IP en ambos
lados"*.

---

## PARTE 3 — SimulQUERY v5 (rama `v5` en `simulador_v4`, a partir de `Felipe`)

Commit `e3ceb85`: *"Añadir SimulQUERY v5: generación determinista de
carga MongoDB por CLI"*. Paquete nuevo `com.simulador.v5`; no se tocó
ninguna clase de v4 ni la UI JSF (`SimuladorBean`/`index.xhtml` siguen
igual).

### 3.1 Qué se hizo, con evidencia

- **Configuración JSON sin librerías nuevas**: `V5Config.cargarDesdeArchivo`
  ([V5Config.java](src/main/java/com/simulador/v5/V5Config.java)
  líneas 29–118) usa `org.bson.Document.parse(...)`, que ya es parte del
  driver de MongoDB (dependencia existente en `pom.xml`), con los valores
  por defecto exactos que pediste (semilla 20261127, sitios i9/Ryzen,
  pesos 0.25 cada operación, `preferredSize=14`, `preferredWeight=4`,
  `pinned={"Ryzen":["PixelData"]}`, `maxProjection=8`, los tres
  `predicateAttributes`).
- **Toda la aleatoriedad por un único `Random(seed)`**
  ([AleatorioV5.java](src/main/java/com/simulador/v5/AleatorioV5.java)):
  ni `Math.random()` ni `UUID.randomUUID()` aparecen en el paquete
  `com.simulador.v5` (verificado con grep). Incluye un **reloj simulado
  determinista** (`siguienteFecha()`, líneas 36–42) en vez del reloj real
  del sistema — necesario para que dos corridas con la misma semilla
  produzcan el mismo archivo byte a byte (si hubiera usado
  `System.currentTimeMillis()`, el campo `"t":{"$date":...}` habría
  cambiado entre corridas aunque todo lo demás fuera idéntico).
- **Sin `$sample`**: `cargarEsquema`
  ([GeneradorV5.java](src/main/java/com/simulador/v5/GeneradorV5.java)
  líneas 162–184) lee un único documento real ordenado por `_id`
  (`find().sort(Sorts.ascending("_id")).limit(1)`); `cargarDocumentosPredicado`
  (líneas 211–227) lee, una sola vez, los valores de los tres
  `predicateAttributes` de **todos** los documentos ordenados por `_id`
  (proyección `{_id, SOPInstanceUID, MediaStorageSOPInstanceUID,
  StudyTime}`), y el documento para cada predicado se elige por índice
  con `aleatorio.nextInt(documentosPredicado.size())`
  (`valorRealPredicado`, líneas 379–382). Ningún `Aggregates.sample` en
  todo el paquete.
- **Preferencia por atributos sin traslape + `pinned` exclusivo**
  (`elegirPreferidosYCandidatosPorSitio`, líneas 229–270): por cada
  atributo fijado en `pinned` se asigna directamente al sitio indicado y
  se saca de la bolsa común; el resto de la bolsa se reparte entre sitios
  sorteando con el `Random` hasta llenar `preferredSize` por sitio (nunca
  se repite un atributo entre sitios, porque sale de la bolsa en cuanto
  se asigna). Además, `candidatosPorSitio` excluye de cada sitio
  cualquier atributo fijado a **otro** sitio (líneas 263–269): así
  `"pertenecen solo al sitio indicado"` se interpretó de forma estricta
  — un atributo con `pinned` a Ryzen nunca es ni siquiera candidato para
  una operación de i9, no solo que tenga menor peso.
- **Muestreo ponderado sin reemplazo** (`AleatorioV5.muestreoPonderadoSinReemplazo`,
  líneas 90–112): usado para la proyección de `find` (tamaño uniforme
  `[1, maxProjection]`, `GeneradorV5.generarFind` líneas 384–388), el
  atributo del `$set` de `update` (excluyendo `_id`, `PixelData` y los
  `predicateAttributes`, `generarUpdate` líneas 420–426) y el atributo del
  documento de `insert` (`generarInsert` líneas 476–479). El predicado
  (`elegirPredicado`, líneas 375–378) es **siempre uniforme** sobre los
  tres `predicateAttributes`, sin ponderar, y **siempre `$eq`** —
  ningún otro operador aparece en el código de v5.
- **Reparto de operaciones entre sitios**: si `siteShares` no viene en el
  JSON, `distribuirOperacionesConSemilla` (líneas 300–317) es el mismo
  algoritmo "stars and bars" de
  [GeneradorLogMongoDB.distribuirOperaciones](src/main/java/com/simulador/simulacion/GeneradorLogMongoDB.java#L337),
  con los cortes aleatorios tomados del `Random` de la semilla en vez de
  `Math.random()`.
- **Mismo formato de log que v4**: cada línea se construye con
  `org.bson.Document` anidado exactamente igual que v4
  (`t.$date`, `s`, `c`, `id`, `ctx`, `msg`, y dentro de `attr`:
  `type/ns/appName/command/lsid/$db` + `remote/protocol/durationMillis`
  + los campos propios de cada tipo de operación), y se serializa con
  `.toJson()` (siempre JSON válido, a diferencia de algunos fragmentos de
  v4 donde el operador de comparación no llevaba comillas). Confirmé por
  separado, simulando en Python el armado de cadena de v4
  (`construirLogFind`), que **`remote` vive dentro de `attr`** en el log
  real de v4 (no al nivel superior como parecía a primera vista al leer
  el código), así que `GeneradorV5.escribirLineaLog`
  (líneas 517–525) replica exactamente ese anidamiento — es el mismo que
  lee `HMongo.crearEsquema()` (`j2 = JSONObject(j.get("attr")); j2.get("remote")`).
  `"id"` es siempre `51803` (constante `ID_LOG_SLOW_QUERY`, línea 29).
- **CLI**: [SimulQueryV5.java](src/main/java/com/simulador/v5/SimulQueryV5.java)
  — `java -cp ... com.simulador.v5.SimulQueryV5 config.json [dirSalida]`.
  No se tocó `SimuladorBean`/`index.xhtml`.
- **Salidas** (`GeneradorV5.ejecutar`, líneas 60–130), todas con la
  semilla en el nombre: `mongod_seed<semilla>.log`,
  `operations_seed<semilla>.jsonl` (una línea por operación, con `seq`,
  `site`, `ip`, `type`, `filter`/`projection`/`update`/`document` y
  `measure` = `true` solo en `find`/`update`) y `run_seed<semilla>.json`
  (configuración resuelta, subconjuntos preferidos por sitio, operaciones
  por sitio y tipo, y frecuencia de acceso a cada atributo por sitio).

### 3.2 Pruebas (sobre la colección real `pancreas_ct_tcia.instances`, solo lectura)

Corrida de referencia: configuración por defecto (10 000 operaciones,
semilla `20261127`, sitios `i9`/`Ryzen`). Compilado con `mvn -o compile`
(BUILD SUCCESS) y ejecutado dos veces con la misma semilla y una vez con
otra (`seed=99`), vía `java -cp <clases+driver mongo> com.simulador.v5.SimulQueryV5 config.json dirSalida`.

**a) Determinismo byte a byte**

| Archivo (semilla 20261127) | SHA-256 (corrida 1) | SHA-256 (corrida 2) |
|---|---|---|
| `mongod_seed20261127.log` | `d8a5f8a077c217dfb05af50210d6c26a5a1475a8623e6ba4ec24860a9840f12e` | igual |
| `operations_seed20261127.jsonl` | `0970f65c0983e3828709274dd0a4bfbef8a31975fffe230271670459a59ef938`¹ | igual |
| `run_seed20261127.json` | `dd55cf718150055ae3af39a3ef5373604fda66e8da9cc4a8cbebf02a5c5f32c2` | igual |

¹ Nota: el hash de 64 caracteres hex es el correcto (`sha256sum` lo
confirma de forma independiente); un `String.format("%02x", b)` sin
`&0xff` sobre un `byte` con signo imprimía más de 2 dígitos para bytes
negativos — se detectó y corrigió en
[GeneradorV5.java](src/main/java/com/simulador/v5/GeneradorV5.java#L137)
antes de esta prueba (afectaba solo al hash impreso en consola, no a los
archivos generados).

`diff` entre las dos corridas (mismos tres archivos) → sin diferencias
(`LOG IDENTICAL`, `JSONL IDENTICAL`, `RUN IDENTICAL`), y `sha256sum`
calculado de forma independiente coincide con el que imprime el programa
en ambas corridas.

Con `seed=99` (resto de la configuración igual), los tres archivos
(`mongod_seed99.log`, `operations_seed99.jsonl`, `run_seed99.json`) dan
hashes **distintos** a los de la semilla 20261127
(`9b4b3126...`, `1b003364...`, `b4eddf77...`).

**b) `PixelData` por sitio (del `run_seed20261127.json` generado)**

```
preferredSets.i9        → 14 atributos, sin "PixelData"
preferredSets.Ryzen     → 14 atributos, con "PixelData"
preferredSets.i9 ∩ preferredSets.Ryzen = {}  (sin traslape)
attributeFrequencyPerSite.i9.PixelData    = 0
attributeFrequencyPerSite.Ryzen.PixelData = 117
```
`PixelData` aparece en Ryzen con más frecuencia que en i9 (de hecho, cero
veces en i9, por la exclusión estricta de `pinned` explicada arriba).

Revisando las 2541 operaciones `update` de `operations_seed20261127.jsonl`:
**ninguna** tiene en su `$set` a `PixelData`, `SOPInstanceUID`,
`MediaStorageSOPInstanceUID` ni `StudyTime` (0 de 2541).

**c) Unicidad de los filtros**

De las 10 000 operaciones, 7497 tienen `filter` (`find`+`update`+`delete`).
Se ejecutó `countDocuments(filtro)` contra la colección real para cada
una (programa Java auxiliar con el driver de Mongo, sin escribir nada):
**las 7497 encontraron exactamente 1 documento** (0 incorrectas). Se
repitió la misma prueba con la corrida de `seed=99` (10 000 operaciones,
7445 con filtro): también **0 incorrectas**.

### 3.3 Pendiente explícito (no abordado, como pediste)

No se modificó la transferencia de fragmentos vía GridFS ni nada
relacionado con el bucket `fs`; queda para el siguiente paso.
