# Verificación de migraciones verticales en XAMANA y verticalDin

Alcance: solo fragmentación **vertical** (no se tocaron rutas horizontales
ni híbridas). No se ejecutó nada contra `pancreas_ct_tcia` (ni i9 ni
Ryzen) en esta tarea — es un cambio de código, verificado solo con
compilación. Sin push en ningún repo.

Diagnóstico completo (hecho antes de tocar ningún código) en
[`verificacion_migracion_diagnostico.md`](verificacion_migracion_diagnostico.md).
Resumen: ni verticalDin ni la ruta relacional de xamana (MySQL/Postgres)
verificaban nada antes de borrar el origen; solo la ruta MongoDB de
xamana (construida en la fase 3 de este proyecto) ya lo hacía.

---

## Cambios — xamana (rama `experimento-pancreas`)

Archivo: [`src/main/java/org/xamana/db/bd.java`](../xamana/src/main/java/org/xamana/db/bd.java).
Commit: **`f0b683c`** — "Verificar filas copiadas antes de borrar la tabla
origen en vertical MySQL/Postgres".

1. `crearTablaVerticalMySQL(TablaCosto frag)` (antes línea 1697, ahora
   `public boolean crearTablaVerticalMySQL(...)`): después del bucle que
   copia filas al fragmento destino, cuenta las filas ya insertadas en la
   tabla del fragmento (`select count(*) from <fragmento>`) y las compara
   contra `num` (el conteo del origen, que el método ya calculaba para el
   propio bucle de copia). Si no coinciden: no se registra el fragmento
   ni sus atributos en xamana (el bloque "Insertar a XAMANA" queda
   gateado por `if (ok)`), se guarda el detalle en
   `this.mensajeErrorTransferencia`, y el método devuelve `false`.
2. `crearTablaVerticalPostgres(TablaCosto frag)` (antes línea 1807,
   ahora `boolean`): mismo patrón exacto, con `AccesoDatosPG`.
3. `fragmentarVertical(ArrayList<TablaCosto> es)` (línea 1519): en los
   bloques `tipoBD.compareTo("a")` y `tipoBD.compareTo("b")/"c"`, ahora
   acumula `todoVerificado` sobre el resultado de cada
   `crearTablaVerticalMySQL`/`crearTablaVerticalPostgres` (mismo patrón
   `todoVerificado` que ya usaba el bloque `"d"` de MongoDB, reutilizado
   tal cual). Si `!todoVerificado`, el método retorna **antes** de la
   "SECCIÓN DE ELIMINAR" (el `CREATE TABLE ... AS SELECT <PK>` + `DROP
   TABLE` + `rename`): no se toca la tabla origen y no se actualiza
   `tabla.ndesempenio`.
4. La ruta MongoDB (`tipoBD.compareTo("d")`, `crearTablaVerticalMongo`,
   línea 1993) **no se modificó** — se confirmó que ya verificaba
   documentos y GridFS antes de borrar (ver diagnóstico, sección 2).

**Reutilización**: el patrón `todoVerificado` + `this.mensajeErrorTransferencia`
que ya existía para MongoDB se reutilizó tal cual para MySQL y Postgres,
en vez de inventar un mecanismo nuevo.

**Compilación**: `mvn -o compile` → **BUILD SUCCESS**.

**Limitación honesta**: `this.mensajeErrorTransferencia` ya se expone por
`getMensajeErrorTransferencia()` y lo lee `EsquemaVerticalMongoCLI`
(línea 137), pero `BDJB.java` (la interfaz JSF) no lo muestra en pantalla
después de llamar a `fragmentarVertical` — esto ya era así para la ruta
MongoDB antes de esta tarea (no es un hueco nuevo introducido aquí), y no
se corrigió porque la tarea pidió reutilizar el mecanismo existente, no
rediseñar la interfaz. El error queda disponible vía el getter y, en el
caso de MySQL/Postgres como en el de Mongo, impreso en consola por el
`printStackTrace`/flujo normal del programa.

---

## Cambios — verticalDin (rama `master`, sin crear ramas nuevas)

Archivos: [`src/main/java/verticaldin/Fragmentador.java`](../verticalDin/src/main/java/verticaldin/Fragmentador.java)
y [`src/main/java/verticaldin/Vigilante.java`](../verticalDin/src/main/java/verticaldin/Vigilante.java).
Commit: **`e184144`** — "Verificar copia en destino antes de borrar
datos de origen en la fragmentación vertical".

1. `generarFragmentoMySQL()` (línea 121 → ahora `private boolean`):
   después de insertar en la tabla del fragmento, cuenta filas en destino
   (`select count(*) from <fragmento>`) y las compara contra
   `arr.size()` (filas leídas del origen). Si no coinciden: imprime
   `"ERROR DE VERIFICACION: ..."` con los números exactos, **no** registra
   el fragmento en xamana, **no** hace `ALTER TABLE ... DROP COLUMN` del
   origen, y retorna `false`.
2. `generarFragmentoPost()` (línea 255 → ahora `boolean`): mismo patrón
   con `AccesoDatosPG`.
3. `generarFragmentoMongo()` (línea 400 → ahora `boolean`): cuenta
   documentos copiados (`nDocCopiados`) contra `docOrigen.countDocuments()`
   antes del bloque "Registrar datos en xamana"; si no coinciden, no
   registra el fragmento ni hace `unset` de atributos en el origen, y
   retorna `false`.
4. `generarFragmentos()` (línea 66): antes devolvía `true`
   incondicionalmente sin importar el resultado interno; ahora devuelve
   el `boolean` real de la rama que ejecutó (MySQL/Postgres/Mongo).
5. **`Vigilante.java`**, los tres puntos donde se llama a
   `eliminarOrigenMySQL`/`eliminarOrigenPost`/`eliminarOrigenMongo`
   (antes líneas 404, 1086, 1377) — el borrado final de la tabla/colección
   origen completa cuando ya solo le queda la PK: antes se ejecutaban
   **sin condición alguna**, inmediatamente después de
   `fragmentador.generarFragmentos()`. Ahora cada uno captura el
   `boolean` de retorno (`verificado`) y solo llama a `eliminarOrigenX`
   si `verificado == true`; si no, imprime
   `"ERROR DE VERIFICACION: no se borra el fragmento original ..."` y
   deja el destino tal como quedó, para revisión manual. Este era el
   hueco más serio del diagnóstico: antes, una copia fallida igual
   terminaba en el borrado completo de la tabla/colección origen.

**No se agregó verificación de GridFS en verticalDin** porque esa ruta no
transfiere archivos de GridFS (se confirmó con una búsqueda en el código:
no hay ninguna referencia a GridFS en el proyecto) — tal como pidió el
usuario, no se agregó transferencia donde no existía.

**Compilación**: `mvn -o compile` → **BUILD SUCCESS** (verificado dos
veces: después del cambio en `Fragmentador.java` y de nuevo después del
cambio en `Vigilante.java`).

**Limitación observada, no corregida** (fuera del alcance estricto de "no
borrar sin verificar"): en los tres puntos de `Vigilante.java` donde
`f.isFragmentoTabla()` es verdadero (líneas ~379, ~1061, ~1352 del
original), después de `generarFragmentos()` el código actualiza el
modelo en memoria (`this.datosBD.getTabla().getAtributos()`) quitando los
atributos migrados, **sin mirar tampoco el resultado de
`generarFragmentos()`** — a diferencia de los tres puntos corregidos
arriba, estos no llegan a borrar nada de una base de datos real (solo
actualizan el objeto Java en memoria), por lo que quedan fuera de la
regla "los datos de origen... solo se borran después de verificar", pero
se señala la inconsistencia por honestidad.

---

## Resumen de la regla aplicada

| Proyecto | Gestor | Antes | Después |
|---|---|---|---|
| xamana | MySQL | Sin verificación | Verifica filas copiadas antes de `DROP TABLE` |
| xamana | Postgres/Postgres-XL | Sin verificación | Verifica filas copiadas antes de `DROP TABLE` |
| xamana | MongoDB | Ya verificaba (fase 3) | Sin cambios, confirmado |
| verticalDin | MySQL | Sin verificación | Verifica filas antes de `DROP COLUMN` y antes de `eliminarOrigenMySQL` |
| verticalDin | Postgres/Postgres-XL | Sin verificación | Verifica filas antes de `DROP COLUMN` y antes de `eliminarOrigenPost` |
| verticalDin | MongoDB | Sin verificación | Verifica documentos antes de `unset` y antes de `eliminarOrigenMongo` |

Commits finales: `xamana@f0b683c` (rama `experimento-pancreas`),
`verticalDin@e184144` (rama `master`). Ningún push realizado.
