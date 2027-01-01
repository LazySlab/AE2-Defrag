package dev.ae2defrag;

import appeng.api.AEApi;
import appeng.block.AEBaseBlock;
import appeng.block.storage.BlockDrive;
import appeng.client.render.BlockRenderInfo;
import appeng.client.render.blocks.RenderDrive;
import appeng.tile.storage.TileDrive;
import appeng.util.Platform;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.ReflectionHelper;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import org.apache.logging.log4j.LogManager;

/** To this version of AE2 all disks look the same in a drive. Ours are to look like what they are. */
public final class Client extends AE2Defrag.Proxy {
    private static IIcon main, secondary;

    @Override
    void preInit() {
        MinecraftForge.EVENT_BUS.register(this);
        try {
            var drive = (AEBaseBlock) AEApi.instance().definitions().blocks().drive().maybeBlock().get();
            ReflectionHelper.setPrivateValue(AEBaseBlock.class, drive, new BlockRenderInfo(new Drive()), "renderInfo");
        } catch (RuntimeException ex) {
            LogManager.getLogger(AE2Defrag.ID).warn("In a drive, defrag cells will look like any other disk", ex);
        }
    }

    @SubscribeEvent
    public void icons(TextureStitchEvent.Pre event) {
        if (event.map.getTextureType() != 0) return;
        main = event.map.registerIcon(AE2Defrag.ID + ":drive/defrag_cell");
        secondary = event.map.registerIcon(AE2Defrag.ID + ":drive/secondary_defrag_cell");
    }

    /** Draws ours over what AE2 has drawn, with a hole where the light is. */
    private static final class Drive extends RenderDrive {
        @Override
        public boolean renderInWorld(BlockDrive block, IBlockAccess world, int x, int y, int z, RenderBlocks renderer) {
            boolean drawn = super.renderInWorld(block, world, x, y, z, renderer);
            var drive = (TileDrive) block.getTileEntity(world, x, y, z);
            if (drive == null) return drawn;
            ForgeDirection up = drive.getUp(), front = drive.getForward(), side = Platform.crossProduct(front, up);
            // RenderDrive puts the light in the opposite corner on these faces.
            boolean flipped = front == ForgeDirection.DOWN || front == ForgeDirection.UP && up == ForgeDirection.SOUTH;
            var cells = drive.getStorageTypes();
            var quads = Tessellator.instance;
            for (int row = 0; row < 5; row++) for (int column = 0; column < 2; column++) {
                var stack = cells[row * 2 + 1 - column];
                if (stack == null || !(stack.getItem() instanceof DefragCell cell)) continue;
                var icon = cell instanceof DefragCell.Main ? main : secondary;
                quads.setBrightness(world.getLightBrightnessForSkyBlocks(x + front.offsetX, y + front.offsetY, z + front.offsetZ, 0));
                quads.setColorOpaque_I(0xFFFFFF);
                int left = 2 + column * 7, top = 1 + row * 3;
                // Both ways round, so that it does not matter which one is the front.
                for (int corner : new int[] {0, 1, 2, 3, 3, 2, 1, 0}) {
                    int u = corner == 0 || corner == 3 ? 0 : 5, v = corner < 2 ? 0 : 2;
                    quads.addVertexWithUV(x + at(front.offsetX, side.offsetX, up.offsetX, left + u, top + v), y + at(front.offsetY, side.offsetY, up.offsetY, left + u, top + v),
                            z + at(front.offsetZ, side.offsetZ, up.offsetZ, left + u, top + v), icon.getInterpolatedU(flipped ? 6 - u : 1 + u), icon.getInterpolatedV(flipped ? 3 - v : 1 + v));
                }
            }
            return drawn;
        }

        /** Where a point of the front is along one axis, in sixteenths from the top, and a hair in front of it. */
        private static double at(int front, int side, int up, int u, int v) {
            if (front != 0) return front > 0 ? 1.002 : -0.002;
            return side != 0 ? (side > 0 ? u : 16 - u) / 16.0 : (up > 0 ? 16 - v : v) / 16.0;
        }
    }
}
