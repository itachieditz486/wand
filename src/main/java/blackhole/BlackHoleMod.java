package blackhole;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;

public class BlackHoleMod implements ModInitializer {
    /** Blocks. 40 gives a hole about 5 chunks wide. */
    static int radius = 40;

    @Override
    public void onInitialize() {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM,
                Identifier.fromNamespaceAndPath("blackhole", "black_hole_wand"));
        Item wand = Registry.register(BuiltInRegistries.ITEM, key,
                new WandItem(new Item.Properties().setId(key).stacksTo(1).rarity(Rarity.EPIC)));

        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(e -> e.accept(wand));
        ServerTickEvents.END_SERVER_TICK.register(server -> BlackHole.tickAll());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> BlackHole.stopAll());

        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
            Commands.literal("blackhole")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("stop").executes(c -> {
                    BlackHole.stopAll();
                    return 1;
                }))
                .then(Commands.literal("radius")
                    .then(Commands.argument("blocks", IntegerArgumentType.integer(10, 64))
                        .executes(c -> {
                            radius = IntegerArgumentType.getInteger(c, "blocks");
                            c.getSource().sendSystemMessage(Component.literal("Black hole radius: " + radius));
                            return 1;
                        })))));
    }
}
