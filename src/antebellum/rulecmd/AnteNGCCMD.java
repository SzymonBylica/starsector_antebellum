package antebellum.rulecmd;

import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.rulecmd.BaseCommandPlugin;
import com.fs.starfarer.api.util.Misc.Token;

/**
 * New-game-creation rules while Antebellum is enabled.
 */
public class AnteNGCCMD extends BaseCommandPlugin {

	@Override
	public boolean execute(String ruleId, InteractionDialogAPI dialog, List<Token> params, Map<String, MemoryAPI> memoryMap) {
		if (params.isEmpty()) return false;
		String command = params.get(0).getString(memoryMap);
		if ("isAntebellum".equals(command)) {
			return true;
		}
		if ("occupationTooltips".equals(command)) {
			return applyOccupationTooltips(dialog);
		}
		return false;
	}

	protected boolean applyOccupationTooltips(InteractionDialogAPI dialog) {
		if (dialog == null) return false;
		OptionPanelAPI options = dialog.getOptionPanel();
		options.setTooltip("ngcWolf",
				"The Wolf-class is a sleek and deadly combat frigate with middling logistical stats.\n\n"
						+ "Best used near civilization, or with the support of other ships with better capacity for carrying fuel and supplies.");
		options.setTooltip("ngcWayfarer",
				"The Wayfarer is an ungainly vessel with an excellent capacity for carrying cargo, fuel, and crew.\n\n"
						+ "Its combat ability is limited, but not to be discounted - designed to operate on the fringes of civilization, this freighter is quite capable of defending itself.");
		options.setTooltip("ngcExplorer",
				"A group of ships capable of performing salvage operations on the fringes of the Sector, and defending itself against most of the threats found there.\n\n"
						+ "Includes a tanker for increased fuel capacity and exploration range, and sufficient cargo capacity to carry the salvage back to the Core Worlds.");
		options.setTooltip("ngcMerc",
				"A small but highly combat-capable task force geared towards bounty-hunting.\n\n"
						+ "Includes a small tanker to extend its operating range somewhat.");
		options.setTooltip("ngcRandom",
				"A randomized collection of ships, slightly weaker overall than either of the \"faster start\" options, but roughly in the same category.");
		return true;
	}
}