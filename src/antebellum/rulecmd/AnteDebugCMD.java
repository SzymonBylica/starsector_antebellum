package antebellum.rulecmd;

import java.util.List;
import java.util.Map;

import org.lwjgl.input.Keyboard;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.campaign.rules.MemKeys;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.rulecmd.BaseCommandPlugin;
import com.fs.starfarer.api.impl.campaign.rulecmd.FireAll;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.util.Misc.Token;

import antebellum.AnteIds;
import antebellum.debug.AnteDebugUtils;
import antebellum.debug.AnteDebugUtils.DiploMode;
import antebellum.intel.saw.SecondAIWar;

/**
 * Market dialog debug menu for the Second AI War event, so it can be tested without Console Commands.
 *
 * AnteDebugCMD enabled         - condition: the debug menu is switched on in settings.json (or dev mode is on)
 * AnteDebugCMD isDebugOption   - condition: the selected $option belongs to this menu
 * AnteDebugCMD select          - script: handles the selected option
 */
public class AnteDebugCMD extends BaseCommandPlugin {

	public static final String PREFIX = "ante_dbg_";
	public static final String OPEN = PREFIX + "open";
	public static final String BACK = PREFIX + "back";
	public static final String START = PREFIX + "start";
	public static final String END = PREFIX + "end";
	public static final String BALANCE = PREFIX + "balance_";
	public static final String DEVASTATION = PREFIX + "devastation_";
	public static final String CREDITS = PREFIX + "credits";
	public static final String DIPLO_FRIENDLY = PREFIX + "diplo_friendly";
	public static final String DIPLO_HOSTILE = PREFIX + "diplo_hostile";
	public static final String DIPLO_NORMAL = PREFIX + "diplo_normal";

	protected static final int[] BALANCE_STEPS = {10, 50, -10, -50};
	protected static final int[] DEVASTATION_STEPS = {25, 100, -25, -100};

	@Override
	public boolean execute(String ruleId, InteractionDialogAPI dialog, List<Token> params, Map<String, MemoryAPI> memoryMap) {
		if (params.isEmpty()) return false;
		String command = params.get(0).getString(memoryMap);

		if ("enabled".equals(command)) {
			return Global.getSettings().isDevMode() || Global.getSettings().getBoolean(AnteIds.SETTING_DEBUG_MENU);
		}

		String option = memoryMap.get(MemKeys.LOCAL).getString("$option");
		if ("isDebugOption".equals(command)) {
			return option != null && option.startsWith(PREFIX);
		}

		if ("select".equals(command) && dialog != null && option != null) {
			select(dialog, memoryMap, option);
			return true;
		}
		return false;
	}

	protected void select(InteractionDialogAPI dialog, Map<String, MemoryAPI> memoryMap, String option) {
		TextPanelAPI text = dialog.getTextPanel();

		if (BACK.equals(option)) {
			dialog.getOptionPanel().clearOptions();
			FireAll.fire(null, dialog, memoryMap, "PopulateOptions");
			return;
		}

		if (OPEN.equals(option)) {
			showMenu(dialog);
			return;
		}

		if (START.equals(option)) {
			if (SecondAIWar.hasEnded()) {
				text.addPara("The Second AI War has already ended and cannot be started again.");
			} else {
				SecondAIWar.start(text);
			}
		} else if (END.equals(option)) {
			SecondAIWar.end();
			text.addPara("The Second AI War event has been ended without a winner.");
		} else if (option.startsWith(BALANCE)) {
			SecondAIWar.addBalance(parseAmount(option, BALANCE), dialog);
		} else if (option.startsWith(DEVASTATION)) {
			SecondAIWar.addDevastation(parseAmount(option, DEVASTATION), dialog);
		} else if (CREDITS.equals(option)) {
			AnteDebugUtils.addCredits(AnteDebugUtils.DEFAULT_CREDIT_GRANT, text);
		} else if (DIPLO_FRIENDLY.equals(option)) {
			AnteDebugUtils.setDiploMode(DiploMode.FRIENDLY, text);
		} else if (DIPLO_HOSTILE.equals(option)) {
			AnteDebugUtils.setDiploMode(DiploMode.HOSTILE, text);
		} else if (DIPLO_NORMAL.equals(option)) {
			AnteDebugUtils.setDiploMode(DiploMode.NORMAL, text);
		}

		showMenu(dialog);
	}

	protected static int parseAmount(String option, String prefix) {
		String s = option.substring(prefix.length());
		if (s.startsWith("m")) return -Integer.parseInt(s.substring(1));
		return Integer.parseInt(s);
	}

	protected static String amountId(String prefix, int amount) {
		return prefix + (amount < 0 ? "m" + (-amount) : "" + amount);
	}

	protected void showMenu(InteractionDialogAPI dialog) {
		TextPanelAPI text = dialog.getTextPanel();
		String status = SecondAIWar.getStatus();
		if (status == null || status.trim().isEmpty()) {
			status = "The Second AI War event status is unavailable.";
		}
		text.addPara("[Antebellum debug] " + status, Misc.getGrayColor());

		OptionPanelAPI options = dialog.getOptionPanel();
		options.clearOptions();
		if (SecondAIWar.hasEnded()) {
			text.addPara("[Antebellum debug] The Second AI War has ended and cannot be started again.", Misc.getGrayColor());
		} else if (!SecondAIWar.isActive()) {
			options.addOption("Start the Second AI War event", START);
		} else {
			for (int step : BALANCE_STEPS) {
				String side = step > 0 ? "toward a Hegemony victory" : "toward a Tri-Tachyon victory";
				options.addOption("Balance " + signed(step) + " (" + side + ")", amountId(BALANCE, step));
			}
			for (int step : DEVASTATION_STEPS) {
				options.addOption("Devastation " + signed(step), amountId(DEVASTATION, step));
			}
			options.addOption("End the Second AI War event (no winner)", END);
		}
		options.addOption("Add 1,000,000 credits", CREDITS);
		options.addOption("Set diplomacy: friendly with everyone", DIPLO_FRIENDLY);
		options.addOption("Set diplomacy: hostile with everyone", DIPLO_HOSTILE);
		options.addOption("Set diplomacy: back to normal", DIPLO_NORMAL);
		options.addOption("Back", BACK);
		options.setShortcut(BACK, Keyboard.KEY_ESCAPE, false, false, false, true);
	}

	protected static String signed(int value) {
		return value > 0 ? "+" + value : "" + value;
	}
}
