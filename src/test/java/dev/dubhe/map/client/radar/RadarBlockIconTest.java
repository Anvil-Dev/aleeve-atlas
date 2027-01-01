package dev.dubhe.map.client.radar;

import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class RadarBlockIconTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void differentBlocksAndFacingsUseSeparateSlotsWhileIdenticalStatesShareOne() {
        var cache = new RadarIconCache<Object>(4);
        var sand = Blocks.SAND.defaultBlockState();
        var gravel = Blocks.GRAVEL.defaultBlockState();
        var north = Blocks.ANVIL.defaultBlockState().setValue(AnvilBlock.FACING, Direction.NORTH);
        var east = north.setValue(AnvilBlock.FACING, Direction.EAST);
        for (var state : List.of(sand, gravel, north, east)) {
            var key = RadarModelIcons.blockKey(state);
            assertSame(state, key);
            assertNotNull(cache.reserve(key));
            cache.nextFrame();
        }
        var sameFacing = east.setValue(AnvilBlock.FACING, Direction.NORTH);
        assertSame(cache.get(north), cache.get(RadarModelIcons.blockKey(sameFacing)));
        assertNull(cache.reserve(RadarModelIcons.blockKey(sameFacing)));
    }

    @Test
    void missingAndAirDisplaysDoNotReserveAnIcon() {
        assertNull(RadarModelIcons.blockKey(null));
        assertNull(RadarModelIcons.blockKey(Blocks.AIR.defaultBlockState()));
        assertNull(RadarModelIcons.blockKey(Blocks.CAVE_AIR.defaultBlockState()));
    }

    @Test
    void minecartIncludesBothVehicleAndCargoEvenWhenEmpty() {
        var gold = Blocks.GOLD_BLOCK.defaultBlockState();
        var cart = new RadarModelIcons.MinecartIcon(EntityTypes.MINECART, gold);
        assertNotEquals(RadarModelIcons.blockKey(gold), cart);
        assertNotEquals(new RadarModelIcons.MinecartIcon(EntityTypes.CHEST_MINECART, gold), cart);
        assertNotEquals(new RadarModelIcons.MinecartIcon(EntityTypes.MINECART, Blocks.AIR.defaultBlockState()), cart);
    }
}
