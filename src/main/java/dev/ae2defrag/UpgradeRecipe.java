package dev.ae2defrag;

import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;

/** Like any shapeless recipe, but the acceleration cards in the old cell go over into the new one. */
final class UpgradeRecipe extends ShapelessRecipe {
    static final class Serializer extends ShapelessRecipe.Serializer {
        @Override public UpgradeRecipe fromJson(ResourceLocation id, JsonObject json) { return new UpgradeRecipe(super.fromJson(id, json)); }
        @Override public UpgradeRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) { return new UpgradeRecipe(super.fromNetwork(id, buffer)); }
    }

    private UpgradeRecipe(ShapelessRecipe recipe) { super(recipe.getId(), recipe.getGroup(), recipe.category(), recipe.getResultItem(null), recipe.getIngredients()); }

    @Override public RecipeSerializer<?> getSerializer() { return AE2Defrag.UPGRADE; }

    @Override
    public ItemStack assemble(CraftingContainer input, RegistryAccess registries) {
        var result = super.assemble(input, registries);
        for (int i = 0; i < input.getContainerSize(); i++) {
            var stack = input.getItem(i);
            if (stack.getItem() instanceof DefragCell && stack.hasTag()) result.setTag(stack.getTag().copy());
        }
        return result;
    }
}
