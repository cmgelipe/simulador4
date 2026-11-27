package com.simulador.v5;

/**
 * Un atributo de primer nivel del esquema (nombre + categoría de tipo
 * según com.simulador.simulacion.TraductorTipoDato), tal como lo infiere
 * GeneradorV5 a partir de un único documento real (sin $sample).
 */
public class EsquemaAtributo {

    private final String nombre;
    private final int tipo;

    public EsquemaAtributo(String nombre, int tipo) {
        this.nombre = nombre;
        this.tipo = tipo;
    }

    public String getNombre() {
        return nombre;
    }

    public int getTipo() {
        return tipo;
    }
}
