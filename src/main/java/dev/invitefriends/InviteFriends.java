package dev.invitefriends;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.HttpUtil;

public final class InviteFriends implements ClientModInitializer {
    /** Same port every time, so the invite address stays the same. */
    private static final int PORT = 25565;

    private volatile Upnp router;
    private volatile int mappedPort;
    private boolean busy;

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
                dispatcher.register(ClientCommands.literal("invite").executes(context -> {
                    invite(Minecraft.getInstance());
                    return 1;
                })));

        // Remove the router rule when the world closes.
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> closePort());
    }

    private void invite(Minecraft client) {
        IntegratedServer server = client.getSingleplayerServer();
        if (server == null) {
            say(client, Component.literal("Open your own singleplayer world first."));
            return;
        }
        if (busy) {
            say(client, Component.literal("Still working on it..."));
            return;
        }
        // Fall back to a random port if the usual one is taken.
        if (!server.isPublished()
                && !server.publishServer(MinecraftServer.MultiplayerScope.LAN, false, PORT)
                && !server.publishServer(MinecraftServer.MultiplayerScope.LAN, false, HttpUtil.getAvailablePort())) {
            say(client, Component.literal("Could not open the world."));
            return;
        }

        int port = server.getPort();
        busy = true;
        if (port != PORT) {
            say(client, Component.literal("Port " + PORT + " was not used, so your address is different this time."));
        }
        say(client, Component.literal("Asking your router to open port " + port + "..."));

        // Router requests are slow, so keep them off the game thread.
        CompletableFuture.runAsync(() -> {
            try {
                Upnp found = Upnp.discover();
                found.open(port);
                router = found;
                mappedPort = port;
                if (!server.isRunning()) {
                    closePort();
                    return;
                }

                String ip = found.externalIp();
                if (Upnp.isPrivate(ip)) {
                    closePort();
                    client.execute(() -> say(client, Component.literal(
                            "Your internet connection blocks incoming players (double router or carrier NAT). "
                            + "Use a tunnel such as playit.gg instead.")));
                    return;
                }

                String address = ip + ":" + port;
                client.execute(() -> {
                    client.keyboardHandler.setClipboard(address);
                    MutableComponent link = Component.literal("[click to copy your invite address]")
                            .withStyle(style -> style
                                    .withColor(ChatFormatting.GREEN)
                                    .withClickEvent(new ClickEvent.CopyToClipboard(address)));
                    say(client, Component.literal("Copied! Send it only to friends. ").append(link));
                });
            } catch (IOException e) {
                client.execute(() -> say(client, Component.literal(e.getMessage())));
            } finally {
                client.execute(() -> busy = false);
            }
        });
    }

    private synchronized void closePort() {
        if (router == null) return;
        try {
            router.close(mappedPort);
        } catch (IOException e) {
            System.err.println("[Invite Friends] Could not close port " + mappedPort + ": " + e.getMessage());
        }
        router = null;
    }

    private static void say(Minecraft client, Component message) {
        if (client.player != null) client.player.sendSystemMessage(message);
    }
}
