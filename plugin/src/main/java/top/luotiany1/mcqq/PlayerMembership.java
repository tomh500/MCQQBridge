package top.luotiany1.mcqq;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.types.InheritanceNode;

/** Only the authenticated binding result controls this membership. */
final class PlayerMembership {
    static void synchronize(UUID session, boolean bound) throws Exception {
        net.luckperms.api.LuckPerms permissions = LuckPermsProvider.get();
        User user = permissions.getUserManager().loadUser(session).get(5, TimeUnit.SECONDS);
        InheritanceNode player = InheritanceNode.builder("player").build();
        boolean present = user.getNodes().contains(player);
        if (present == bound) return;
        if (bound) user.data().add(player);
        else user.data().remove(player);
        permissions.getUserManager().saveUser(user).get(5, TimeUnit.SECONDS);
        permissions.getMessagingService().ifPresent(service -> service.pushUserUpdate(user));
    }
}

