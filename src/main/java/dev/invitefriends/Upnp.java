package dev.invitefriends;

import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.*;

/** Asks the home router (using UPnP) to forward a port to this computer. */
public final class Upnp {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(4))
            .build();

    private final URI control;
    private final String service;
    private final String localIp;

    Upnp(URI control, String service, String localIp) {
        this.control = control;
        this.service = service;
        this.localIp = localIp;
    }

    /** Searches the local network for a router that supports UPnP. */
    public static Upnp discover() throws IOException {
        String[] targets = {
                "urn:schemas-upnp-org:device:InternetGatewayDevice:1",
                "urn:schemas-upnp-org:device:InternetGatewayDevice:2"
        };
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(3000);
            InetAddress group = InetAddress.getByName("239.255.255.250");
            for (String target : targets) {
                byte[] request = ("M-SEARCH * HTTP/1.1\r\n"
                        + "HOST: 239.255.255.250:1900\r\n"
                        + "MAN: \"ssdp:discover\"\r\n"
                        + "MX: 2\r\n"
                        + "ST: " + target + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
                socket.send(new DatagramPacket(request, request.length, group, 1900));
            }

            long end = System.currentTimeMillis() + 5000;
            byte[] buffer = new byte[2048];
            while (System.currentTimeMillis() < end) {
                DatagramPacket reply = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(reply);
                } catch (SocketTimeoutException e) {
                    break;
                }
                String text = new String(reply.getData(), 0, reply.getLength(), StandardCharsets.US_ASCII);
                Matcher location = Pattern.compile("(?im)^location:\\s*(\\S+)").matcher(text);
                if (!location.find()) continue;
                try {
                    Upnp router = fromDescription(URI.create(location.group(1)));
                    if (router != null) return router;
                } catch (IOException | IllegalArgumentException ignored) {
                    // Not a usable router. Try the next reply.
                }
            }
        }
        throw new IOException("No UPnP router found. Turn on UPnP in your router settings.");
    }

    static Upnp fromDescription(URI description) throws IOException {
        String xml = send(HttpRequest.newBuilder(description).timeout(Duration.ofSeconds(4)).GET().build());
        Matcher services = Pattern.compile("(?s)<service>(.*?)</service>").matcher(xml);
        while (services.find()) {
            String block = services.group(1);
            String type = tag(block, "serviceType");
            String path = tag(block, "controlURL");
            if (type == null || path == null) continue;
            if (!type.contains("WANIPConnection") && !type.contains("WANPPPConnection")) continue;

            // Find which of this computer's addresses the router can reach.
            try (DatagramSocket probe = new DatagramSocket()) {
                probe.connect(InetAddress.getByName(description.getHost()), 1900);
                return new Upnp(description.resolve(path), type, probe.getLocalAddress().getHostAddress());
            }
        }
        return null;
    }

    public void open(int port) throws IOException {
        soap("AddPortMapping",
                "<NewRemoteHost></NewRemoteHost>"
                + "<NewExternalPort>" + port + "</NewExternalPort>"
                + "<NewProtocol>TCP</NewProtocol>"
                + "<NewInternalPort>" + port + "</NewInternalPort>"
                + "<NewInternalClient>" + localIp + "</NewInternalClient>"
                + "<NewEnabled>1</NewEnabled>"
                + "<NewPortMappingDescription>Minecraft Invite Friends</NewPortMappingDescription>"
                + "<NewLeaseDuration>0</NewLeaseDuration>");
    }

    public void close(int port) throws IOException {
        soap("DeletePortMapping",
                "<NewRemoteHost></NewRemoteHost>"
                + "<NewExternalPort>" + port + "</NewExternalPort>"
                + "<NewProtocol>TCP</NewProtocol>");
    }

    public String externalIp() throws IOException {
        String ip = tag(soap("GetExternalIPAddress", ""), "NewExternalIPAddress");
        if (ip == null || ip.isBlank()) throw new IOException("Router did not report a public address.");
        return ip.trim();
    }

    /** True if the address is not reachable from the internet (double router or carrier NAT). */
    public static boolean isPrivate(String ip) {
        String[] p = ip.split("\\.");
        if (p.length != 4) return false;
        int a = Integer.parseInt(p[0]);
        int b = Integer.parseInt(p[1]);
        return a == 0 || a == 10 || a == 127
                || (a == 172 && b >= 16 && b <= 31)
                || (a == 192 && b == 168)
                || (a == 100 && b >= 64 && b <= 127)
                || (a == 169 && b == 254);
    }

    private String soap(String action, String arguments) throws IOException {
        String body = "<?xml version=\"1.0\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>"
                + "<u:" + action + " xmlns:u=\"" + service + "\">" + arguments + "</u:" + action + ">"
                + "</s:Body></s:Envelope>";
        return send(HttpRequest.newBuilder(control)
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "text/xml; charset=\"utf-8\"")
                .header("SOAPAction", "\"" + service + "#" + action + "\"")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build());
    }

    private static String send(HttpRequest request) throws IOException {
        try {
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                String reason = tag(response.body(), "errorDescription");
                throw new IOException("Router refused: " + (reason != null ? reason : "HTTP " + response.statusCode()));
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        }
    }

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("(?s)<" + name + ">(.*?)</" + name + ">").matcher(xml);
        return m.find() ? m.group(1).trim() : null;
    }
}
