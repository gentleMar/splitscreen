package local.splitscreen.client;

import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelFuture;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import local.splitscreen.mixin.IntegratedServerAccessor;
import local.splitscreen.mixin.ServerConnectionListenerAccessor;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.entity.player.PlayerNegotiationEvent;

record LocalWorld(IntegratedServer server, List<ChannelFuture> listeners, ChannelFuture listener,
                  GameProfile guest, int port, boolean wasOnline) implements AutoCloseable {
    static LocalWorld open(IntegratedServer server, String hostName) throws IOException {
        if (server.isPublished()) {
            throw new IOException("The current world is already open to LAN");
        }
        String name = hostName.equalsIgnoreCase("SplitScreenP2") ? "SplitScreenP2_" : "SplitScreenP2";
        GameProfile guest = UUIDUtil.createOfflineProfile(name);
        var connection = server.getConnection();
        var listeners = ((ServerConnectionListenerAccessor) connection).splitscreen$getChannels();
        ChannelFuture listener;
        synchronized (listeners) {
            connection.startTcpServerListener(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), 0);
            listener = listeners.getLast();
        }
        int port = ((InetSocketAddress) listener.channel().localAddress()).getPort();
        boolean wasOnline = server.usesAuthentication();
        server.setUsesAuthentication(false);
        ((IntegratedServerAccessor) server).splitscreen$setPublishedPort(port);
        return new LocalWorld(server, listeners, listener, guest, port, wasOnline);
    }

    void negotiate(PlayerNegotiationEvent event) {
        if (event.getConnection().channel().parent() == listener.channel()
                && !guest.getId().equals(event.getProfile().getId())) {
            event.getConnection().disconnect(Component.translatable("splitscreen.guest.reserved"));
        }
    }

    @Override
    public void close() {
        listener.channel().close();
        listeners.remove(listener);
        ((IntegratedServerAccessor) server).splitscreen$setPublishedPort(-1);
        server.setUsesAuthentication(wasOnline);
        if (server.isRunning()) {
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(guest.getId());
                if (player != null) {
                    player.connection.disconnect(Component.translatable("splitscreen.guest.ended"));
                }
            });
        }
    }
}
