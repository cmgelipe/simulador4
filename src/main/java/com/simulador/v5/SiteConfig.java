package com.simulador.v5;

/**
 * Un sitio de la configuración de v5: nombre lógico, IP y puerto con los
 * que aparecerá en el campo "remote" del log simulado.
 */
public class SiteConfig {

    private final String name;
    private final String ip;
    private final int port;

    public SiteConfig(String name, String ip, int port) {
        this.name = name;
        this.ip = ip;
        this.port = port;
    }

    public String getName() {
        return name;
    }

    public String getIp() {
        return ip;
    }

    public int getPort() {
        return port;
    }

    public String getRemote() {
        return ip + ":" + port;
    }
}
