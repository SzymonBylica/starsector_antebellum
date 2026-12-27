package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWInvasionMission;
import antebellum.intel.saw.SAWStrategicBombing;

/**
 * AnteWarBombard: spawn a Second AI War strategic bombing mission.
 * nachiketa: Tri-Tachyon strategic bombing of Nachiketa.
 * eochu: Hegemony strategic bombing of Eochu Bres.
 * This is not the Hegemony pacification of Eochu Bres. That mission stays on AnteWarInvade eochu.
 */
public class AnteWarBombard extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty() || "list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarBombard [nachiketa|eochu]. " + SAWInvasionMission.describeBombingOptions());
			return CommandResult.SUCCESS;
		}

		String result;
		if ("nachiketa".equalsIgnoreCase(trimmed) || "naraka".equalsIgnoreCase(trimmed)) {
			result = SAWStrategicBombing.debugNachiketa();
		} else if ("eochu".equalsIgnoreCase(trimmed) || "eochu_bres".equalsIgnoreCase(trimmed)
				|| "bres".equalsIgnoreCase(trimmed)) {
			result = SAWStrategicBombing.debugEochu();
		} else {
			Console.showMessage("AnteWarBombard accepts nachiketa or eochu. "
					+ "Hegemony pacification of Eochu Bres stays on AnteWarInvade eochu. "
					+ SAWInvasionMission.describeBombingOptions());
			return CommandResult.BAD_SYNTAX;
		}

		Console.showMessage(result);
		if (result != null && (result.startsWith("Strategic bombing failed") || result.startsWith("Invasion failed")
				|| result.startsWith("Failed") || result.contains("The Second AI War")
				|| result.contains("already active") || result.contains("is missing")
				|| result.contains("is not owned") || result.contains("already decivilized")
				|| result.contains("ceasefire"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
