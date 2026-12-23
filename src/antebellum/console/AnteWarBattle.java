package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWBattleMission;

/**
 * AnteWarBattle [place] [sources]: spawn a Second AI War battle.
 * Empty args list the places and sources. "random" picks a place and both sources.
 * Glasir does not match and is not replaced with another world.
 */
public class AnteWarBattle extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty() || "list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarBattle <place> [sources]. " + SAWBattleMission.describeOptions());
			return CommandResult.SUCCESS;
		}

		String result = SAWBattleMission.spawn(trimmed);
		Console.showMessage(result);
		if (result != null && (result.contains("failed at") || result.contains("did not match")
				|| result.contains("is not Maxios")
				|| result.contains("The Second AI War") || result.contains("already has a battle")
				|| result.contains("destinations are busy"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
