package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWInvasionMission;

/**
 * AnteWarInvade: spawn the debug pirate invasion from Kanta's Den to Tibicena.
 * The debug force is three fleets totaling the old 450 combat fleet points.
 * Empty args spawn that mission. There is no cooldown.
 */
public class AnteWarInvade extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if ("list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarInvade. " + SAWInvasionMission.describeOptions());
			return CommandResult.SUCCESS;
		}
		if (!trimmed.isEmpty() && !"pirates".equalsIgnoreCase(trimmed) && !"debug".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarInvade currently spawns the debug pirate invasion. "
					+ SAWInvasionMission.describeOptions());
			return CommandResult.BAD_SYNTAX;
		}

		String result = SAWInvasionMission.spawnDebug();
		Console.showMessage(result);
		if (result != null && (result.contains("failed at") || result.startsWith("Failed")
				|| result.contains("The Second AI War") || result.contains("already active")
				|| result.contains("already owned") || result.contains("is missing")
				|| result.contains("is not owned"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
