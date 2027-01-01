package dev.ae2defrag;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;

/** Like any shapeless recipe, but the acceleration cards in the old cell go over into the new one. */
final class UpgradeRecipe extends ShapelessRecipe {
    static final class Serializer implements RecipeSerializer<UpgradeRecipe> {
        private static final MapCodec<UpgradeRecipe> CODEC = SHAPELESS_RECIPE.codec().xmap(UpgradeRecipe::new, recipe -> recipe);
        private static final StreamCodec<RegistryFriendlyByteBuf, UpgradeRecipe> STREAM_CODEC = SHAPELESS_RECIPE.streamCodec().map(UpgradeRecipe::new, recipe -> recipe);
        @Override public MapCodec<UpgradeRecipe> codec() { return CODEC; }
        @Override public StreamCodec<RegistryFriendlyByteBuf, UpgradeRecipe> streamCodec() { return STREAM_CODEC; }
    }

    private UpgradeRecipe(ShapelessRecipe recipe) { super(recipe.getGroup(), recipe.category(), recipe.getResultItem(null), recipe.getIngredients()); }

    @Override public RecipeSerializer<?> getSerializer() { return AE2Defrag.UPGRADE.get(); }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        var result = super.assemble(input, registries);
        for (var stack : input.items()) if (stack.getItem() instanceof DefragCell) result.applyComponents(stack.getComponentsPatch());
        return result;
    }
}
