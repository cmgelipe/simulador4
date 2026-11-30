# Diagnóstico — verificación antes de borrar en migraciones verticales

Alcance: solo fragmentación **vertical** (no horizontal, no híbrida), en
`verticalDin` (observer-fragmenter) y `xamana` (rama `experimento-pancreas`).
Diagnóstico hecho leyendo el código tal como estaba antes de cualquier
cambio de esta tarea.

## 1. verticalDin

Archivo: [`src/main/java/verticaldin/Fragmentador.java`](../verticalDin/src/main/java/verticaldin/Fragmentador.java).

Este es el "Algorithm 1" del proyecto: migra un fragmento vertical al
sitio destino. Soporta tres gestores a través de `generarFragmentos()`
(línea 66), que despacha según `datosBD.getTipoBD()`: `"a"` → MySQL,
`"b"`/`"c"` → Postgres/Postgres-XL (comparten la misma ruta de código,
no hay una implementación separada para Postgres-XL), `"d"` → MongoDB.

| Gestor | Método | Copia | Verificación antes de borrar | Borrado del origen |
|---|---|---|---|---|
| MySQL | `generarFragmentoMySQL()` (línea 121) | `SELECT` de los atributos del fragmento, `INSERT` fila por fila en la tabla nueva (líneas 142-166) | **Ninguna** | `ALTER TABLE ... DROP COLUMN` por cada atributo no-PK, inmediatamente después de registrar el fragmento en xamana (línea 219) |
| Postgres/Postgres-XL | `generarFragmentoPost()` (línea 239) | Igual patrón que MySQL (líneas 271-296) | **Ninguna** | `ALTER TABLE ... DROP COLUMN` (línea 347) |
| MongoDB | `generarFragmentoMongo()` (línea 367) | `find().projection(...)` + `insertOne` documento por documento (líneas 384-387) | **Ninguna** | `updateMany(new Document(), unset(atributo))` sobre la colección origen, por cada atributo no-PK (línea 441) |

En los tres casos el orden real es: **copiar → registrar el fragmento en
xamana → borrar del origen**, sin ningún paso de verificación entre la
copia y el borrado. Si la copia se corta a la mitad (conexión perdida,
excepción en medio del bucle, etc.), el código ya habría registrado el
fragmento en xamana y además habría empezado a borrar columnas/atributos
del origen sin saber si el destino quedó completo.

Además, hay un segundo punto de borrado, separado del anterior:
`eliminarOrigenMySQL`/`eliminarOrigenPost`/`eliminarOrigenMongo` (líneas
508, 532, 556) hacen `DROP TABLE`/`.drop()` de la tabla/colección origen
**completa**, para el caso en que ya solo le queda la llave primaria.
Estos tres métodos se invocan desde
[`Vigilante.java`](../verticalDin/src/main/java/verticaldin/Vigilante.java)
(líneas 404, 1086, 1377) **incondicionalmente** después de llamar a
`fragmentador.generarFragmentos()`, sin mirar su valor de retorno —y
`generarFragmentos()` (línea 76, antes del cambio) siempre devolvía
`true` sin importar lo que pasara adentro. Es decir: aunque la copia al
destino hubiera fallado silenciosamente, `eliminarOrigenX` igual se
ejecutaba y borraba la tabla/colección origen completa.

## 2. xamana

Archivo: [`src/main/java/org/xamana/db/bd.java`](../xamana/src/main/java/org/xamana/db/bd.java),
método `fragmentarVertical(ArrayList<TablaCosto> es)` (línea 1519).

Despacha igual que verticalDin por `getTipoBD()`: `"a"` → MySQL, `"b"`/`"c"`
→ Postgres/Postgres-XL (misma ruta de código, sin implementación separada
para Postgres-XL), `"d"` → MongoDB.

| Gestor | Crea fragmento | Verificación antes de borrar | Borrado del origen |
|---|---|---|---|
| MySQL (`"a"`) | `crearTablaVerticalMySQL()` (línea 1697), copia fila por fila sin verificar conteo | **Ninguna** | Sección "SECCIÓN DE ELIMINAR" (líneas 1542-1556): crea tabla temporal con solo la PK, `DROP TABLE` de la tabla origen completa, renombra la temporal a la original — **sin ninguna comprobación de que los fragmentos ya se copiaron bien** |
| Postgres/Postgres-XL (`"b"`/`"c"`) | `crearTablaVerticalPostgres()` (línea 1807 original), mismo patrón que MySQL | **Ninguna** | Mismo patrón (líneas 1579-1594): `DROP TABLE` sin verificación |
| MongoDB (`"d"`) | `crearTablaVerticalMongo()` (línea 1993) | **Sí, ya existía** (ver abajo) | Gateado por la verificación |

**Confirmación de que la ruta de MongoDB ya verifica (desde la fase 3 de
este proyecto):** `crearTablaVerticalMongo()` (línea 1993) copia
documentos y cuenta cuántos copió (`nDocCopiados`, línea 2028), compara
contra `docOrigen.countDocuments()` (líneas 2048-2053) y, si el atributo
es multimedia con GridFS, copia los archivos con
`TransferenciaGridFS.copiarArchivos` y los verifica con
`TransferenciaGridFS.verificarArchivos` (líneas 2061-2079) comparando
cantidad de archivos y bytes. El método devuelve `boolean ok`. En
`fragmentarVertical()`, el bloque `tipoBD.compareTo("d")` (línea 1598)
acumula `todoVerificado` sobre todos los fragmentos (línea 1610) y, si
algo falló, **retorna antes de la "sección de eliminar"** (líneas
1615-1629): no borra GridFS del origen ni hace `unset` de la colección
original. Solo si `todoVerificado` es verdadero se ejecuta el borrado
(`TransferenciaGridFS.borrarArchivos` y `unset`, líneas 1654-1677). Esta
ruta ya cumplía la regla pedida antes de esta tarea; no se modificó su
lógica de verificación, solo se confirmó.

Las rutas de MySQL y Postgres, en cambio, **no tenían ningún gate
equivalente**: `crearTablaVerticalMySQL`/`crearTablaVerticalPostgres`
eran `void` y `fragmentarVertical()` pasaba directo de crear los
fragmentos a la sección de eliminar, sin mirar si algo falló.

## 3. Resumen de huecos encontrados (antes del cambio)

| Proyecto | Gestor | ¿Verificaba antes de borrar? |
|---|---|---|
| verticalDin | MySQL | No |
| verticalDin | Postgres/Postgres-XL | No |
| verticalDin | MongoDB | No |
| verticalDin | (los 3) borrado final `eliminarOrigenX` | No (se ejecutaba sin mirar si `generarFragmentos()` tuvo éxito) |
| xamana | MySQL | No |
| xamana | Postgres/Postgres-XL | No |
| xamana | MongoDB | **Sí** (ya existente, fase 3) |

Continúa en `verificacion_migracion_informe.md` con los cambios hechos
para cerrar los huecos de la tabla anterior (todos menos la fila ya
marcada como "Sí").
