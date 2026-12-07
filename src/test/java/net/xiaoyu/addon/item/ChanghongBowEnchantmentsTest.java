package net.xiaoyu.addon.item;

import com.mojang.serialization.Lifecycle;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChanghongBowEnchantmentsTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static RegistryAccess.Frozen createEnchantmentRegistryAccess() {
        MappedRegistry<Enchantment> registry = new MappedRegistry<>(Registries.ENCHANTMENT, Lifecycle.stable());
        registerEnchantment(registry, Enchantments.POWER, 5);
        registerEnchantment(registry, Enchantments.MULTISHOT, 1);
        registerEnchantment(registry, Enchantments.PUNCH, 2);
        registry.freeze();
        List<Registry<?>> registries = new ArrayList<>();
        BuiltInRegistries.REGISTRY.forEach(registries::add);
        registries.add(registry);
        return new RegistryAccess.ImmutableRegistryAccess(registries).freeze();
    }

    private static void registerEnchantment(MappedRegistry<Enchantment> registry,
            ResourceKey<Enchantment> key, int maxLevel) {
        Enchantment.EnchantmentDefinition definition = Enchantment.definition(
                HolderSet.empty(),
                10,
                maxLevel,
                Enchantment.constantCost(1),
                Enchantment.constantCost(20),
                1,
                EquipmentSlotGroup.MAINHAND);
        Enchantment enchantment = Enchantment.enchantment(definition).build(key.location());
        registry.register(key, enchantment, RegistrationInfo.BUILT_IN);
    }

    @Test
    void singleplayerClientThreadSelectsClientRegistriesAndNeverFallsBackToServer() {
        RegistryAccess.Frozen serverAccess = createEnchantmentRegistryAccess();
        RegistryAccess.Frozen clientAccess = createEnchantmentRegistryAccess();

        HolderLookup.Provider selectedOnClientThread = ChanghongBowEnchantments.selectRegistries(
                () -> false,
                () -> serverAccess,
                () -> clientAccess);
        assertSame(clientAccess, selectedOnClientThread);

        // 客户端尚未加载世界时必须返回 null，绝不能错拿到单人内置服务端的注册表
        HolderLookup.Provider selectedBeforeClientWorld = ChanghongBowEnchantments.selectRegistries(
                () -> false,
                () -> serverAccess,
                () -> null);
        assertNull(selectedBeforeClientWorld);

        // 单人内置服务端线程上调用必须使用服务端注册表
        HolderLookup.Provider selectedOnServerThread = ChanghongBowEnchantments.selectRegistries(
                () -> true,
                () -> serverAccess,
                () -> clientAccess);
        assertSame(serverAccess, selectedOnServerThread);
    }

    @Test
    void dedicatedServerAndMultiplayerClientSelectOwnRegistries() {
        RegistryAccess.Frozen serverAccess = createEnchantmentRegistryAccess();
        RegistryAccess.Frozen clientAccess = createEnchantmentRegistryAccess();

        assertSame(serverAccess, ChanghongBowEnchantments.selectRegistries(() -> true, () -> serverAccess, null));
        assertSame(serverAccess, ChanghongBowEnchantments.selectRegistries(() -> false, () -> serverAccess, null));
        assertSame(clientAccess, ChanghongBowEnchantments.selectRegistries(null, null, () -> clientAccess));
    }

    @Test
    void crossRegistryHoldersFailClientPacketEncodingWhileMatchingRegistriesRoundTrip() {
        RegistryAccess.Frozen serverAccess = createEnchantmentRegistryAccess();
        RegistryAccess.Frozen clientAccess = createEnchantmentRegistryAccess();

        // 复现单人世界崩溃：客户端发包（clientAccess）去编码拿着服务端注册表 Holder 的附魔弓
        ItemStack wrongRegistryBow = ChanghongBowEnchantments.applyPlusBowEnchantments(
                new ItemStack(Items.BOW), serverAccess);
        RegistryFriendlyByteBuf clientBufForWrong = new RegistryFriendlyByteBuf(Unpooled.buffer(), clientAccess);
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> ItemStack.STREAM_CODEC.encode(clientBufForWrong, wrongRegistryBow));
        assertTrue(thrown.getMessage() != null && thrown.getMessage().contains("Can't find id for"),
                "Expected missing enchantment id error, got: " + thrown.getMessage());

        // 修复后：客户端上下文（entries.getContext().holders() / 客户端注册表）构造的附魔弓能正常编码解码
        ItemStack clientRegistryBow = ChanghongBowEnchantments.applyPlusBowEnchantments(
                new ItemStack(Items.BOW), clientAccess);
        RegistryFriendlyByteBuf clientBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), clientAccess);
        ItemStack.STREAM_CODEC.encode(clientBuf, clientRegistryBow);

        ItemStack decoded = ItemStack.STREAM_CODEC.decode(clientBuf);
        assertEquals(0, clientBuf.readableBytes());

        ItemEnchantments enchantments = decoded.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        HolderLookup.RegistryLookup<Enchantment> clientLookup = clientAccess.lookupOrThrow(Registries.ENCHANTMENT);
        assertEquals(ChanghongBowEnchantments.POWER_LEVEL,
                enchantments.getLevel(clientLookup.getOrThrow(Enchantments.POWER)));
        assertEquals(ChanghongBowEnchantments.MULTISHOT_LEVEL,
                enchantments.getLevel(clientLookup.getOrThrow(Enchantments.MULTISHOT)));
        assertEquals(ChanghongBowEnchantments.PUNCH_LEVEL,
                enchantments.getLevel(clientLookup.getOrThrow(Enchantments.PUNCH)));
    }

    @Test
    void nullOrEmptyRegistriesGracefullyReturnUnenchantedBow() {
        ItemStack withNull = ChanghongBowEnchantments.applyPlusBowEnchantments(new ItemStack(Items.BOW), null);
        assertTrue(withNull.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty());

        ItemStack withEmpty = ChanghongBowEnchantments.applyPlusBowEnchantments(
                new ItemStack(Items.BOW), RegistryAccess.EMPTY);
        assertTrue(withEmpty.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty());
    }
}
