package antebellum.rulecmd;

import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.rulecmd.BaseCommandPlugin;
import com.fs.starfarer.api.util.Misc.Token;

import antebellum.AnteIds;

/**
 * New-game-creation rules while Antebellum is enabled.
 */
public class AnteNGCCMD extends BaseCommandPlugin {

	public static final String OPT_ORIGINAL = "ante_ngcStartOriginal";
	public static final String OPT_188 = "ante_ngcSkip";
	public static final String OPT_DEBUG_SAVE_FLEET = "ante_ngcDebugSaveFleet";

	/** Survives new-game creation in this process if the NGC memory flag does not. */
	protected static boolean pendingSawStart;

	/** Survives new-game creation in this process if the NGC memory flag does not. */
	protected static boolean pendingDebugSaveFleet;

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
		if ("startDateOptions".equals(command)) {
			return applyStartDateOptions(dialog);
		}
		if ("mark188".equals(command)) {
			pendingSawStart = true;
			return true;
		}
		if ("markDebugSaveFleet".equals(command)) {
			pendingDebugSaveFleet = true;
			return true;
		}
		if ("redisplayStartDates".equals(command)) {
			if (dialog != null) dialog.getOptionPanel().clearOptions();
			return true;
		}
		return false;
	}

	/** True when the live start was chosen. Does not clear the choice. */
	public static boolean isPendingSawStart() {
		if (pendingSawStart) return true;
		return Global.getSector() != null
				&& Global.getSector().getMemoryWithoutUpdate().getBoolean(AnteIds.MEM_START_SAW_188);
	}

	/** Called once the new campaign exists. The live startup script runs only when that start was chosen. */
	public static boolean consumePendingSawStart() {
		boolean pending = isPendingSawStart();
		pendingSawStart = false;
		return pending;
	}

	/** True when the debug save-fleet occupation was chosen. Does not clear the choice. */
	public static boolean isPendingDebugSaveFleet() {
		if (pendingDebugSaveFleet) return true;
		return Global.getSector() != null
				&& Global.getSector().getMemoryWithoutUpdate().getBoolean(AnteIds.MEM_DEBUG_SAVE_FLEET);
	}

	/** Called after the debug save fleet has been applied. */
	public static void consumePendingDebugSaveFleet() {
		pendingDebugSaveFleet = false;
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
		options.setTooltip(OPT_DEBUG_SAVE_FLEET,
				"Debug start for faster testing. Replaces the occupation fleet with the 26-ship fleet from the vanilla Szymon save, plus that save's crew and cargo resources.\n\n"
						+ "Starts at character level 10 with unspent skill points. Does not copy character skills, officers, credits, or other campaign state.");
		return true;
	}

	protected boolean applyStartDateOptions(InteractionDialogAPI dialog) {
		if (dialog == null) return false;
		OptionPanelAPI options = dialog.getOptionPanel();
		options.setEnabled(OPT_ORIGINAL, false);
		options.setTooltip(OPT_ORIGINAL, "Coming soon. This start date cannot be selected.");
		options.setTooltip(OPT_188, "Skip the tutorial and start in February, cycle 188. The Second AI War starts at the beginning of March, cycle 189.");
		return true;
	}
}