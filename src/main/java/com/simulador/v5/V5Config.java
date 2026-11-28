package com.simulador.v5;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;

/**
 * Configuración de una corrida de SimulQUERY v5, leída de un archivo JSON.
 * Usa org.bson.Document.parse (ya es dependencia del proyecto vía el
 * driver de MongoDB) para no añadir ninguna librería JSON nueva.
 */
public class V5Config {

    private long seed = 20261127L;
    private String mongoUri = "127.0.0.1:27017";
    private String database = "pancreas_ct_tcia";
    private String collection = "instances";
    private int nOperations = 10000;
    private final Map<String, Double> opWeights = new LinkedHashMap<>();
    private final List<SiteConfig> sites = new ArrayList<>();
    private List<Integer> siteShares = null;
    private int preferredSize = 14;
    private double preferredWeight = 4.0;
    private final Map<String, List<String>> pinned = new LinkedHashMap<>();
    private int maxProjection = 8;
    private final List<String> predicateAttributes = new ArrayList<>();
    private int patternsPerSite = 4;
    private int patternMinSize = 3;
    private int patternMaxSize = 8;

    public static V5Config cargarDesdeArchivo(Path ruta) throws IOException {
        String texto = Files.readString(ruta, StandardCharsets.UTF_8);
        Document raiz = Document.parse(texto);
        V5Config cfg = new V5Config();

        if (raiz.containsKey("seed")) {
            cfg.seed = ((Number) raiz.get("seed")).longValue();
        }
        if (raiz.containsKey("mongoUri")) {
            cfg.mongoUri = raiz.getString("mongoUri");
        }
        if (raiz.containsKey("database")) {
            cfg.database = raiz.getString("database");
        }
        if (raiz.containsKey("collection")) {
            cfg.collection = raiz.getString("collection");
        }
        if (raiz.containsKey("nOperations")) {
            cfg.nOperations = ((Number) raiz.get("nOperations")).intValue();
        }

        cfg.opWeights.put("find", 0.25);
        cfg.opWeights.put("update", 0.25);
        cfg.opWeights.put("delete", 0.25);
        cfg.opWeights.put("insert", 0.25);
        if (raiz.get("opWeights") instanceof Document) {
            Document ow = (Document) raiz.get("opWeights");
            for (String k : ow.keySet()) {
                cfg.opWeights.put(k, ((Number) ow.get(k)).doubleValue());
            }
        }

        if (raiz.get("sites") instanceof List) {
            for (Object o : (List<?>) raiz.get("sites")) {
                Document d = (Document) o;
                cfg.sites.add(new SiteConfig(d.getString("name"), d.getString("ip"),
                        ((Number) d.get("port")).intValue()));
            }
        } else {
            cfg.sites.add(new SiteConfig("i9", "127.0.0.1", 27017));
            cfg.sites.add(new SiteConfig("Ryzen", "127.0.0.2", 27017));
        }

        if (raiz.get("siteShares") instanceof List) {
            cfg.siteShares = new ArrayList<>();
            for (Object o : (List<?>) raiz.get("siteShares")) {
                cfg.siteShares.add(((Number) o).intValue());
            }
        }

        if (raiz.containsKey("preferredSize")) {
            cfg.preferredSize = ((Number) raiz.get("preferredSize")).intValue();
        }
        if (raiz.containsKey("preferredWeight")) {
            cfg.preferredWeight = ((Number) raiz.get("preferredWeight")).doubleValue();
        }

        if (raiz.get("pinned") instanceof Document) {
            Document p = (Document) raiz.get("pinned");
            for (String sitio : p.keySet()) {
                List<String> atrs = new ArrayList<>();
                for (Object o : (List<?>) p.get(sitio)) {
                    atrs.add(o.toString());
                }
                cfg.pinned.put(sitio, atrs);
            }
        } else {
            cfg.pinned.put("Ryzen", List.of("PixelData"));
        }

        if (raiz.containsKey("maxProjection")) {
            cfg.maxProjection = ((Number) raiz.get("maxProjection")).intValue();
        }

        if (raiz.get("predicateAttributes") instanceof List) {
            for (Object o : (List<?>) raiz.get("predicateAttributes")) {
                cfg.predicateAttributes.add(o.toString());
            }
        } else {
            cfg.predicateAttributes.add("SOPInstanceUID");
            cfg.predicateAttributes.add("MediaStorageSOPInstanceUID");
            cfg.predicateAttributes.add("StudyTime");
        }

        if (raiz.containsKey("patternsPerSite")) {
            cfg.patternsPerSite = ((Number) raiz.get("patternsPerSite")).intValue();
        }
        if (raiz.containsKey("patternMinSize")) {
            cfg.patternMinSize = ((Number) raiz.get("patternMinSize")).intValue();
        }
        if (raiz.containsKey("patternMaxSize")) {
            cfg.patternMaxSize = ((Number) raiz.get("patternMaxSize")).intValue();
        }

        return cfg;
    }

    /**
     * Representación de la configuración ya resuelta (con los valores por
     * defecto aplicados) como Document, para volcarla tal cual en run.json.
     */
    public Document aDocument() {
        Document d = new Document();
        d.put("seed", seed);
        d.put("mongoUri", mongoUri);
        d.put("database", database);
        d.put("collection", collection);
        d.put("nOperations", nOperations);
        Document opWeightsDoc = new Document();
        opWeightsDoc.putAll(opWeights);
        d.put("opWeights", opWeightsDoc);
        List<Document> sitiosDoc = new ArrayList<>();
        for (SiteConfig s : sites) {
            sitiosDoc.add(new Document("name", s.getName()).append("ip", s.getIp()).append("port", s.getPort()));
        }
        d.put("sites", sitiosDoc);
        d.put("siteShares", siteShares);
        d.put("preferredSize", preferredSize);
        d.put("preferredWeight", preferredWeight);
        Document pinnedDoc = new Document();
        pinnedDoc.putAll(pinned);
        d.put("pinned", pinnedDoc);
        d.put("maxProjection", maxProjection);
        d.put("predicateAttributes", predicateAttributes);
        d.put("patternsPerSite", patternsPerSite);
        d.put("patternMinSize", patternMinSize);
        d.put("patternMaxSize", patternMaxSize);
        return d;
    }

    public long getSeed() {
        return seed;
    }

    public String getMongoUri() {
        return mongoUri;
    }

    public String getDatabase() {
        return database;
    }

    public String getCollection() {
        return collection;
    }

    public int getNOperations() {
        return nOperations;
    }

    public Map<String, Double> getOpWeights() {
        return opWeights;
    }

    public List<SiteConfig> getSites() {
        return sites;
    }

    public List<Integer> getSiteShares() {
        return siteShares;
    }

    public int getPreferredSize() {
        return preferredSize;
    }

    public double getPreferredWeight() {
        return preferredWeight;
    }

    public Map<String, List<String>> getPinned() {
        return pinned;
    }

    public int getMaxProjection() {
        return maxProjection;
    }

    public List<String> getPredicateAttributes() {
        return predicateAttributes;
    }

    public int getPatternsPerSite() {
        return patternsPerSite;
    }

    public int getPatternMinSize() {
        return patternMinSize;
    }

    public int getPatternMaxSize() {
        return patternMaxSize;
    }
}
