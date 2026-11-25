package local.splitscreen;

import com.mojang.logging.LogUtils;
import local.splitscreen.client.SplitScreenClient;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(value = "splitscreen", dist = Dist.CLIENT)
public final class SplitScreen {
    public static final Logger LOGGER = LogUtils.getLogger();

    public SplitScreen() {
        SplitScreenClient.register();
    }
}
