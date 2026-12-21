package de.jpx3.intave.module.player;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class UserLifetimeServiceTest {
  @Test
  void retryCannotReplaceANewerSessionOrReviveAClosedConnection() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    UserLifetimeService service = new UserLifetimeService();
    EmbeddedChannel channel = new EmbeddedChannel();
    UUID id = UUID.randomUUID();
    Player previous = player(id);
    Player current = player(id);
    User registered = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "player" -> current;
        case "hasPlayer" -> true;
        default -> null;
      });
    try {
      UserRepository.manuallyRegisterUser(current, registered);
      service.finishJoin(previous, channel);
      assertSame(registered, UserRepository.userOf(id));
      UserRepository.unregisterUser(current);
      channel.close();
      service.finishJoin(previous, channel);
      assertFalse(UserRepository.hasUser(previous));
    } finally {
      UserRepository.unregisterUser(current);
      channel.finishAndReleaseAll();
    }
  }

  private static Player player(UUID id) {
    return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getUniqueId" -> id;
        case "getEntityId" -> id.hashCode();
        case "isOnline" -> true;
        default -> null;
      });
  }

  @Test
  void joiningConnectionCanAcquireItsBindingAfterTheFirstLookup() {
    EmbeddedChannel channel = new EmbeddedChannel();
    try {
      channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
      channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
      assertTrue(channel.isActive());
      assertNull(UserLifetimeService.joiningBinding(channel));
      try (Binding binding = Binding.bind(channel)) {
        assertSame(binding, UserLifetimeService.joiningBinding(channel));
        channel.close();
        assertNull(UserLifetimeService.joiningBinding(channel));
      }
    } finally {
      channel.finishAndReleaseAll();
    }
  }
}
