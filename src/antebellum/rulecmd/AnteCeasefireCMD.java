package antebellum.rulecmd;

import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.rulecmd.BaseCommandPlugin;
import com.fs.starfarer.api.util.Misc.Token;

import antebellum.intel.saw.SAWCeasefire;

/**
 * Signs the temporary ceasefire when the player closes the Hanan Pacha outcome dialog.
 */
public class AnteCeasefireCMD extends BaseCommandPlugin {

	@Override
	public boolean execute(String ruleId, InteractionDialogAPI dialog, List<Token> params, Map<String, MemoryAPI> memoryMap) {
		SAWCeasefire.signFromHananClose();
		return true;
	}
}
