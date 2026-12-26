package blackhole;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

public class WandItem extends Item {
    public WandItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (level instanceof ServerLevel server && player instanceof ServerPlayer caster) {
            if (caster.isShiftKeyDown()) {
                BlackHole.stopAll();
            } else if (BlackHole.cast(server, caster)) {
                caster.getCooldowns().addCooldown(caster.getItemInHand(hand), 100);
            }
        }
        return InteractionResult.SUCCESS;
    }
}
