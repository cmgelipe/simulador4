package com.simulador.v5;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoCursor;
import com.mongodb.client.model.Projections;
import com.mongodb.client.model.Sorts;
import com.simulador.datos.AccesoDatosMongoDB;
import com.simulador.simulacion.TraductorTipoDato;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bson.Document;

/**
 * Generador de carga determinista de SimulQUERY v5 para MongoDB. Conserva
 * el formato de log de v4 (el que parsea org.xamana.hMongo.HMongo) y su
 * esquema de clases de acceso a datos (AccesoDatosMongoDB), pero toda la
 * aleatoriedad sale de un único java.util.Random(seed) en vez de
 * Math.random()/UUID.randomUUID(), y no usa $sample en ningún punto.
 */
public class GeneradorV5 {

    private static final int ID_LOG_SLOW_QUERY = 51803;

    private final V5Config cfg;
    private final AleatorioV5 aleatorio;

    private List<EsquemaAtributo> esquema;
    private Map<String, Integer> tipoPorAtributo;
    private List<Document> documentosPredicado; // proyección _id + predicateAttributes, ordenados por _id

    private Map<String, LinkedHashSet<String>> preferidosPorSitio;
    private Map<String, List<String>> candidatosPorSitio; // allAttrs - (pinned a OTRO sitio)

    private Map<String, List<List<String>>> patronesPorSitio; // patrones (listas de atributos) por sitio
    private Map<String, LinkedHashSet<String>> atributosEnPatronesPorSitio; // unión de atributos de los patrones de cada sitio

    private final StringBuilder logMongod = new StringBuilder();
    private final List<Document> operacionesJsonl = new ArrayList<>();
    private final Map<String, Map<String, Integer>> operacionesPorSitioYTipo = new LinkedHashMap<>();
    private final Map<String, Map<String, Integer>> frecuenciaAtributoPorSitio = new LinkedHashMap<>();

    public GeneradorV5(V5Config cfg) {
        this.cfg = cfg;
        this.aleatorio = new AleatorioV5(cfg.getSeed());
    }

    /**
     * Ejecuta la generación completa y escribe las tres salidas en
     * outDir, con la semilla en el nombre de archivo. Devuelve la ruta de
     * run.json.
     */
    public Path ejecutar(Path outDir) throws Exception {
        AccesoDatosMongoDB acceso = new AccesoDatosMongoDB(cfg.getMongoUri(), cfg.getDatabase(),
                cfg.getCollection(), "", "");
        if (!acceso.conectar()) {
            throw new IllegalStateException("No se pudo conectar a " + cfg.getMongoUri());
        }
        try {
            MongoCollection<Document> coleccion = acceso.getMongoClient()
                    .getDatabase(cfg.getDatabase()).getCollection(cfg.getCollection());

            cargarEsquema(coleccion);
            cargarDocumentosPredicado(coleccion);
            elegirPreferidosYCandidatosPorSitio();
            generarPatronesPorSitio();

            for (SiteConfig s : cfg.getSites()) {
                operacionesPorSitioYTipo.put(s.getName(), new LinkedHashMap<>());
                frecuenciaAtributoPorSitio.put(s.getName(), new LinkedHashMap<>());
            }

            int[] operacionesPorSitio = resolverOperacionesPorSitio();

            int seq = 0;
            for (int si = 0; si < cfg.getSites().size(); si++) {
                SiteConfig sitio = cfg.getSites().get(si);
                int conexion = si + 1;
                for (int k = 0; k < operacionesPorSitio[si]; k++) {
                    seq = generarOperacion(seq, sitio, conexion);
                }
            }
        } finally {
            acceso.desconectar();
        }

        Files.createDirectories(outDir);
        String sufijo = "_seed" + cfg.getSeed();
        Path rutaLog = outDir.resolve("mongod" + sufijo + ".log");
        Path rutaOps = outDir.resolve("operations" + sufijo + ".jsonl");
        Path rutaRun = outDir.resolve("run" + sufijo + ".json");

        Files.writeString(rutaLog, logMongod.toString(), StandardCharsets.UTF_8);

        StringBuilder opsTexto = new StringBuilder();
        for (Document d : operacionesJsonl) {
            opsTexto.append(d.toJson()).append('\n');
        }
        Files.writeString(rutaOps, opsTexto.toString(), StandardCharsets.UTF_8);

        Document runDoc = new Document();
        runDoc.put("config", cfg.aDocument());
        Document preferidosDoc = new Document();
        for (Map.Entry<String, LinkedHashSet<String>> e : preferidosPorSitio.entrySet()) {
            preferidosDoc.put(e.getKey(), new ArrayList<>(e.getValue()));
        }
        runDoc.put("preferredSets", preferidosDoc);
        Document patronesDoc = new Document();
        for (Map.Entry<String, List<List<String>>> e : patronesPorSitio.entrySet()) {
            patronesDoc.put(e.getKey(), e.getValue());
        }
        runDoc.put("queryPatterns", patronesDoc);
        runDoc.put("operationsPerSite", toDocumentOfDocuments(operacionesPorSitioYTipo));
        runDoc.put("attributeFrequencyPerSite", toDocumentOfDocuments(frecuenciaAtributoPorSitio));
        Files.writeString(rutaRun, runDoc.toJson(), StandardCharsets.UTF_8);

        System.out.println("Log mongod:      " + rutaLog + " (sha256 " + sha256(rutaLog) + ")");
        System.out.println("operations.jsonl: " + rutaOps + " (sha256 " + sha256(rutaOps) + ")");
        System.out.println("run.json:         " + rutaRun + " (sha256 " + sha256(rutaRun) + ")");

        return rutaRun;
    }

    private Document toDocumentOfDocuments(Map<String, Map<String, Integer>> origen) {
        Document ret = new Document();
        for (Map.Entry<String, Map<String, Integer>> e : origen.entrySet()) {
            Document interno = new Document();
            interno.putAll(e.getValue());
            ret.put(e.getKey(), interno);
        }
        return ret;
    }

    public static String sha256(Path archivo) throws IOException, NoSuchAlgorithmException {
        byte[] contenido = Files.readAllBytes(archivo);
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(contenido);
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------
    // Esquema (sin $sample): un solo documento real, ordenado por _id.
    // ---------------------------------------------------------------
    private void cargarEsquema(MongoCollection<Document> coleccion) {
        Document doc = coleccion.find().sort(Sorts.ascending("_id")).limit(1).first();
        if (doc == null) {
            throw new IllegalStateException("La colección está vacía");
        }
        List<String> nombres = new ArrayList<>();
        for (String campo : doc.keySet()) {
            if (!"_id".equals(campo)) {
                nombres.add(campo);
            }
        }
        nombres.sort(String::compareTo);

        esquema = new ArrayList<>();
        tipoPorAtributo = new LinkedHashMap<>();
        for (String nombre : nombres) {
            Object valor = doc.get(nombre);
            String tipoBson = tipoBson(valor);
            int tipo = TraductorTipoDato.traducir(tipoBson);
            esquema.add(new EsquemaAtributo(nombre, tipo));
            tipoPorAtributo.put(nombre, tipo);
        }
    }

    private String tipoBson(Object valor) {
        if (valor instanceof String) {
            return "string";
        } else if (valor instanceof Double) {
            return "double";
        } else if (valor instanceof Integer) {
            return "int";
        } else if (valor instanceof Long) {
            return "long";
        } else if (valor instanceof Boolean) {
            return "bool";
        } else if (valor instanceof org.bson.types.ObjectId) {
            return "objectId";
        } else if (valor instanceof java.util.Date) {
            return "date";
        } else if (valor instanceof List) {
            return "array";
        } else if (valor instanceof Document) {
            return "object";
        }
        return "string";
    }

    // ---------------------------------------------------------------
    // Valores reales de predicateAttributes: una sola lectura completa,
    // ordenada por _id, en vez de $sample por operación.
    // ---------------------------------------------------------------
    private void cargarDocumentosPredicado(MongoCollection<Document> coleccion) {
        documentosPredicado = new ArrayList<>();
        List<String> campos = new ArrayList<>(cfg.getPredicateAttributes());
        campos.add("_id");
        try (MongoCursor<Document> cursor = coleccion.find()
                .projection(Projections.include(campos))
                .sort(Sorts.ascending("_id"))
                .iterator()) {
            while (cursor.hasNext()) {
                documentosPredicado.add(cursor.next());
            }
        }
        if (documentosPredicado.isEmpty()) {
            throw new IllegalStateException("La colección está vacía");
        }
    }

    // ---------------------------------------------------------------
    // Subconjuntos preferidos por sitio (sin traslape) + candidatos por
    // sitio (excluye lo fijado con "pinned" a otro sitio).
    // ---------------------------------------------------------------
    private void elegirPreferidosYCandidatosPorSitio() {
        List<String> todos = new ArrayList<>();
        for (EsquemaAtributo a : esquema) {
            todos.add(a.getNombre());
        }

        Map<String, String> sitioDeAtributoFijado = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : cfg.getPinned().entrySet()) {
            for (String attr : e.getValue()) {
                sitioDeAtributoFijado.put(attr, e.getKey());
            }
        }

        preferidosPorSitio = new LinkedHashMap<>();
        for (SiteConfig s : cfg.getSites()) {
            preferidosPorSitio.put(s.getName(), new LinkedHashSet<>());
        }

        List<String> pool = new ArrayList<>();
        for (String attr : todos) {
            String sitioFijo = sitioDeAtributoFijado.get(attr);
            if (sitioFijo != null) {
                if (preferidosPorSitio.containsKey(sitioFijo)) {
                    preferidosPorSitio.get(sitioFijo).add(attr);
                }
            } else {
                pool.add(attr);
            }
        }

        for (SiteConfig s : cfg.getSites()) {
            LinkedHashSet<String> preferidos = preferidosPorSitio.get(s.getName());
            while (preferidos.size() < cfg.getPreferredSize() && !pool.isEmpty()) {
                int idx = aleatorio.nextInt(pool.size());
                preferidos.add(pool.remove(idx));
            }
        }

        candidatosPorSitio = new LinkedHashMap<>();
        for (SiteConfig s : cfg.getSites()) {
            List<String> candidatos = new ArrayList<>();
            for (String attr : todos) {
                String sitioFijo = sitioDeAtributoFijado.get(attr);
                if (sitioFijo == null || sitioFijo.equals(s.getName())) {
                    candidatos.add(attr);
                }
            }
            candidatosPorSitio.put(s.getName(), candidatos);
        }
    }

    // ---------------------------------------------------------------
    // Patrones de proyección por sitio (Fase 5, Parte 1): patternsPerSite
    // conjuntos de atributos por sitio, tamaño uniforme en
    // [patternMinSize, patternMaxSize], elegidos sin reemplazo con los
    // pesos de preferencia de ese sitio. Disjuntos entre todos los
    // sitios. _id y predicateAttributes quedan fuera. Los atributos
    // "pinned" a un sitio (p.ej. PixelData a Ryzen) se fuerzan dentro de
    // uno de los patrones de ese sitio.
    // ---------------------------------------------------------------
    private void generarPatronesPorSitio() {
        Set<String> noElegibles = new LinkedHashSet<>(cfg.getPredicateAttributes());

        Map<String, String> sitioDeAtributoFijado = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : cfg.getPinned().entrySet()) {
            for (String attr : e.getValue()) {
                sitioDeAtributoFijado.put(attr, e.getKey());
            }
        }

        Set<String> usadosGlobal = new LinkedHashSet<>();
        patronesPorSitio = new LinkedHashMap<>();
        atributosEnPatronesPorSitio = new LinkedHashMap<>();

        for (SiteConfig s : cfg.getSites()) {
            String nombreSitio = s.getName();
            Set<String> preferidos = preferidosPorSitio.get(nombreSitio);

            List<String> pendientesFijados = new ArrayList<>();
            for (Map.Entry<String, String> e : sitioDeAtributoFijado.entrySet()) {
                if (e.getValue().equals(nombreSitio) && !noElegibles.contains(e.getKey())) {
                    pendientesFijados.add(e.getKey());
                }
            }

            List<List<String>> patrones = new ArrayList<>();
            for (int p = 0; p < cfg.getPatternsPerSite(); p++) {
                int tam = aleatorio.enteroEntre(cfg.getPatternMinSize(), cfg.getPatternMaxSize());
                LinkedHashSet<String> patron = new LinkedHashSet<>();

                while (!pendientesFijados.isEmpty() && patron.size() < tam) {
                    patron.add(pendientesFijados.remove(0));
                }

                List<String> disponibles = new ArrayList<>();
                for (EsquemaAtributo a : esquema) {
                    String nombre = a.getNombre();
                    if (noElegibles.contains(nombre) || usadosGlobal.contains(nombre) || patron.contains(nombre)) {
                        continue;
                    }
                    String sitioFijo = sitioDeAtributoFijado.get(nombre);
                    if (sitioFijo == null || sitioFijo.equals(nombreSitio)) {
                        disponibles.add(nombre);
                    }
                }
                int faltan = tam - patron.size();
                if (faltan > 0 && !disponibles.isEmpty()) {
                    patron.addAll(aleatorio.muestreoPonderadoSinReemplazo(disponibles, preferidos,
                            cfg.getPreferredWeight(), faltan));
                }

                usadosGlobal.addAll(patron);
                patrones.add(new ArrayList<>(patron));
            }
            // Si quedó algún atributo fijado sin lugar (patrones agotados o
            // ya llenos), se agrega al último patrón del sitio.
            if (!pendientesFijados.isEmpty() && !patrones.isEmpty()) {
                List<String> ultimo = patrones.get(patrones.size() - 1);
                for (String attr : pendientesFijados) {
                    if (!ultimo.contains(attr)) {
                        ultimo.add(attr);
                        usadosGlobal.add(attr);
                    }
                }
            }

            patronesPorSitio.put(nombreSitio, patrones);
            LinkedHashSet<String> union = new LinkedHashSet<>();
            for (List<String> patron : patrones) {
                union.addAll(patron);
            }
            atributosEnPatronesPorSitio.put(nombreSitio, union);
        }
    }

    // ---------------------------------------------------------------
    // Reparto de operaciones entre sitios.
    // ---------------------------------------------------------------
    private int[] resolverOperacionesPorSitio() {
        int nSitios = cfg.getSites().size();
        if (cfg.getSiteShares() != null && cfg.getSiteShares().size() == nSitios) {
            int[] ret = new int[nSitios];
            for (int i = 0; i < nSitios; i++) {
                ret[i] = cfg.getSiteShares().get(i);
            }
            return ret;
        }
        return distribuirOperacionesConSemilla(nSitios, cfg.getNOperations());
    }

    /**
     * Mismo método "stars and bars" que distribuirOperaciones() de
     * GeneradorLogMongoDB (v4), pero sacando los cortes del Random de la
     * semilla en vez de Math.random().
     */
    private int[] distribuirOperacionesConSemilla(int nSitios, int totalOperaciones) {
        int[] resultado = new int[Math.max(nSitios, 0)];
        if (nSitios <= 0 || totalOperaciones <= 0) {
            return resultado;
        }
        if (nSitios == 1) {
            resultado[0] = totalOperaciones;
            return resultado;
        }
        int[] cortes = new int[nSitios - 1];
        for (int k = 0; k < cortes.length; k++) {
            cortes[k] = aleatorio.nextInt(totalOperaciones + 1);
        }
        Arrays.sort(cortes);
        int anterior = 0;
        for (int j = 0; j < nSitios; j++) {
            int actual = (j < cortes.length) ? cortes[j] : totalOperaciones;
            resultado[j] = actual - anterior;
            anterior = actual;
        }
        return resultado;
    }

    // ---------------------------------------------------------------
    // Elección del tipo de operación según opWeights.
    // ---------------------------------------------------------------
    private static final List<String> TIPOS_OPERACION = List.of("find", "update", "delete", "insert");

    private String elegirTipoOperacion() {
        double total = 0.0;
        for (String t : TIPOS_OPERACION) {
            total += cfg.getOpWeights().getOrDefault(t, 0.0);
        }
        double r = aleatorio.nextDouble() * total;
        double acumulado = 0.0;
        for (String t : TIPOS_OPERACION) {
            acumulado += cfg.getOpWeights().getOrDefault(t, 0.0);
            if (r < acumulado) {
                return t;
            }
        }
        return TIPOS_OPERACION.get(TIPOS_OPERACION.size() - 1);
    }

    // ---------------------------------------------------------------
    // Generación de una operación.
    // ---------------------------------------------------------------
    private int generarOperacion(int seq, SiteConfig sitio, int conexion) {
        String tipo = elegirTipoOperacion();
        incrementar(operacionesPorSitioYTipo.get(sitio.getName()), tipo);

        switch (tipo) {
            case "find":
                generarFind(seq, sitio, conexion);
                break;
            case "update":
                generarUpdate(seq, sitio, conexion);
                break;
            case "delete":
                generarDelete(seq, sitio, conexion);
                break;
            default:
                generarInsert(seq, sitio, conexion);
                break;
        }
        return seq + 1;
    }

    private void incrementar(Map<String, Integer> mapa, String clave) {
        mapa.merge(clave, 1, Integer::sum);
    }

    private void registrarUso(SiteConfig sitio, String atributo) {
        incrementar(frecuenciaAtributoPorSitio.get(sitio.getName()), atributo);
    }

    private String elegirPredicado(SiteConfig sitio) {
        List<String> predAttrs = cfg.getPredicateAttributes();
        return predAttrs.get(aleatorio.nextInt(predAttrs.size()));
    }

    private Object valorRealPredicado(String atributo) {
        int idx = aleatorio.nextInt(documentosPredicado.size());
        return documentosPredicado.get(idx).get(atributo);
    }

    private void generarFind(int seq, SiteConfig sitio, int conexion) {
        List<List<String>> patrones = patronesPorSitio.get(sitio.getName());
        List<String> proyeccionAttrs = patrones.get(aleatorio.nextInt(patrones.size()));

        String atributoPred = elegirPredicado(sitio);
        Object valor = valorRealPredicado(atributoPred);

        registrarUso(sitio, atributoPred);
        for (String a : proyeccionAttrs) {
            registrarUso(sitio, a);
        }

        Document filtro = new Document(atributoPred, new Document("$eq", valor));
        Document proyeccion = new Document();
        for (String a : proyeccionAttrs) {
            proyeccion.put(a, 1);
        }

        Document comando = new Document("find", cfg.getCollection())
                .append("filter", filtro)
                .append("projection", proyeccion);

        Document attr = new Document("type", "command")
                .append("ns", cfg.getDatabase() + "." + cfg.getCollection())
                .append("appName", "mongosh 1.1.9")
                .append("command", comando)
                .append("lsid", new Document("id", new Document("$uuid", aleatorio.uuid())))
                .append("$db", cfg.getDatabase())
                .append("planSummary", "COLLSCAN")
                .append("keysExamined", 0)
                .append("docsExamined", 77)
                .append("cursorExhausted", true)
                .append("numYields", aleatorio.enteroEntre(0, 2))
                .append("nreturned", 1870)
                .append("queryHash", "4C06B3EF")
                .append("planCacheKey", "4FDA4125")
                .append("reslen", aleatorio.enteroEntre(800, 5000))
                .append("locks", locksLectura())
                .append("storage", new Document("data", new Document("bytesRead", 27422).append("timeReadingMicros", 105)))
                .append("remote", sitio.getRemote())
                .append("protocol", "op_msg")
                .append("durationMillis", aleatorio.enteroEntre(5, 120));

        escribirLineaLog(conexion, attr);

        Document op = new Document("seq", seq).append("site", sitio.getName()).append("ip", sitio.getRemote())
                .append("type", "find").append("filter", filtro).append("projection", proyeccion)
                .append("measure", true);
        operacionesJsonl.add(op);
    }

    private void generarUpdate(int seq, SiteConfig sitio, int conexion) {
        String atributoPred = elegirPredicado(sitio);
        Object valorPred = valorRealPredicado(atributoPred);

        List<String> candidatos = new ArrayList<>(atributosEnPatronesPorSitio.get(sitio.getName()));
        candidatos.remove("PixelData");
        candidatos.removeAll(cfg.getPredicateAttributes());
        String atributoSet = candidatos.get(aleatorio.nextInt(candidatos.size()));
        Object nuevoValor = aleatorio.valorSintetico(tipoPorAtributo.get(atributoSet));

        registrarUso(sitio, atributoPred);
        registrarUso(sitio, atributoSet);

        Document filtro = new Document(atributoPred, new Document("$eq", valorPred));
        Document setDoc = new Document("$set", new Document(atributoSet, nuevoValor));

        Document updateItem = new Document("q", filtro).append("u", setDoc).append("multi", true);
        Document comando = new Document("update", cfg.getCollection())
                .append("updates", List.of(updateItem))
                .append("ordered", true);

        Document attr = new Document("type", "command")
                .append("ns", cfg.getDatabase() + "." + cfg.getCollection())
                .append("appName", "mongosh 1.1.9")
                .append("command", comando)
                .append("lsid", new Document("id", new Document("$uuid", aleatorio.uuid())))
                .append("$db", cfg.getDatabase())
                .append("numYields", aleatorio.enteroEntre(0, 3))
                .append("reslen", aleatorio.enteroEntre(40, 150))
                .append("locks", locksEscritura())
                .append("flowControl", new Document("acquireCount", 2).append("timeAcquiringMicros", 6))
                .append("storage", new Document())
                .append("remote", sitio.getRemote())
                .append("protocol", "op_msg")
                .append("durationMillis", aleatorio.enteroEntre(5, 60));

        escribirLineaLog(conexion, attr);

        Document op = new Document("seq", seq).append("site", sitio.getName()).append("ip", sitio.getRemote())
                .append("type", "update").append("filter", filtro).append("update", setDoc)
                .append("measure", true);
        operacionesJsonl.add(op);
    }

    private void generarDelete(int seq, SiteConfig sitio, int conexion) {
        String atributoPred = elegirPredicado(sitio);
        Object valorPred = valorRealPredicado(atributoPred);
        registrarUso(sitio, atributoPred);

        Document filtro = new Document(atributoPred, new Document("$eq", valorPred));
        Document deleteItem = new Document("q", filtro).append("limit", 0);
        Document comando = new Document("delete", cfg.getCollection())
                .append("deletes", List.of(deleteItem))
                .append("ordered", true);

        Document attr = new Document("type", "command")
                .append("ns", cfg.getDatabase() + "." + cfg.getCollection())
                .append("appName", "mongosh 1.1.9")
                .append("command", comando)
                .append("lsid", new Document("id", new Document("$uuid", aleatorio.uuid())))
                .append("$db", cfg.getDatabase())
                .append("numYields", aleatorio.enteroEntre(0, 4))
                .append("reslen", aleatorio.enteroEntre(30, 100))
                .append("locks", locksEscritura())
                .append("flowControl", new Document("acquireCount", 3).append("timeAcquiringMicros", 13))
                .append("storage", new Document())
                .append("remote", sitio.getRemote())
                .append("protocol", "op_msg")
                .append("durationMillis", aleatorio.enteroEntre(20, 400));

        escribirLineaLog(conexion, attr);

        Document op = new Document("seq", seq).append("site", sitio.getName()).append("ip", sitio.getRemote())
                .append("type", "delete").append("filter", filtro)
                .append("measure", false);
        operacionesJsonl.add(op);
    }

    private void generarInsert(int seq, SiteConfig sitio, int conexion) {
        List<String> candidatos = candidatosPorSitio.get(sitio.getName());
        Set<String> preferidos = preferidosPorSitio.get(sitio.getName());
        String atributo = aleatorio.muestreoPonderadoSinReemplazo(candidatos, preferidos,
                cfg.getPreferredWeight(), 1).get(0);
        Object valor = aleatorio.valorSintetico(tipoPorAtributo.get(atributo));
        registrarUso(sitio, atributo);

        Document documento = new Document(atributo, valor);
        Document comando = new Document("insert", cfg.getCollection())
                .append("documents", List.of(documento))
                .append("ordered", true);

        Document attr = new Document("type", "command")
                .append("ns", cfg.getDatabase() + "." + cfg.getCollection())
                .append("appName", "mongosh 1.1.9")
                .append("command", comando)
                .append("lsid", new Document("id", new Document("$uuid", aleatorio.uuid())))
                .append("$db", cfg.getDatabase())
                .append("ninserted", 1)
                .append("keysInserted", 1)
                .append("numYields", aleatorio.enteroEntre(0, 2))
                .append("reslen", aleatorio.enteroEntre(30, 100))
                .append("locks", locksEscritura())
                .append("flowControl", new Document("acquireCount", 1).append("timeAcquiringMicros", 6))
                .append("storage", new Document("data", new Document("bytesRead", 1114).append("timeReadingMicros", 34)))
                .append("remote", sitio.getRemote())
                .append("protocol", "op_msg")
                .append("durationMillis", aleatorio.enteroEntre(10, 250));

        escribirLineaLog(conexion, attr);

        Document op = new Document("seq", seq).append("site", sitio.getName()).append("ip", sitio.getRemote())
                .append("type", "insert").append("document", documento)
                .append("measure", false);
        operacionesJsonl.add(op);
    }

    private Document locksLectura() {
        return new Document("Global", new Document("acquireCount", new Document("r", 1)))
                .append("Mutex", new Document("acquireCount", new Document("r", 1)));
    }

    private Document locksEscritura() {
        return new Document("ParallelBatchWriterMode", new Document("acquireCount", new Document("r", 2)))
                .append("ReplicationStateTransition", new Document("acquireCount", new Document("w", 3)))
                .append("Global", new Document("acquireCount", new Document("r", 1).append("w", 2)))
                .append("Database", new Document("acquireCount", new Document("w", 2)))
                .append("Collection", new Document("acquireCount", new Document("w", 2)))
                .append("Mutex", new Document("acquireCount", new Document("r", 1)));
    }

    private void escribirLineaLog(int conexion, Document attr) {
        Document linea = new Document("t", new Document("$date", aleatorio.siguienteFecha()))
                .append("s", "I")
                .append("c", "COMMAND")
                .append("id", ID_LOG_SLOW_QUERY)
                .append("ctx", "conn" + conexion)
                .append("msg", "Slow query")
                .append("attr", attr);
        logMongod.append(linea.toJson()).append('\n');
    }
}
