package dev.darknet;

interface IDarkNetService {
    void destroy() = 16777114;
    String start(String configJson) = 1;
    String stop() = 2;
    String status() = 3;
    String log() = 4;
    void setNetwork(long handle) = 5;
    int version() = 6;
    String hotspotInfo() = 7;
    String diagnose() = 8;
    String speedTest(String mode) = 9;
    String restartData() = 10;
    String speedTestUrl(String mode, String url) = 11;
    String renewIp(int attempt) = 12;
}
