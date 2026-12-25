package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWInvasionMission;

/**
 * AnteWarInvade: spawn a debug invasion. Empty args or pirates spawn the pirate invasion.
 * ragnar spawns the Tri-Tachyon invasion of Ragnar Complex. There is no cooldown.
 */
public class AnteWarInvade extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if ("list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarInvade [pirates|ragnar]. " + SAWInvasionMission.describeOptions());
			return CommandResult.SUCCESS;
		}

		String result;
		if (trimmed.isEmpty() || "pirates".equalsIgnoreCase(trimmed) || "debug".equalsIgnoreCase(trimmed)) {
			result = SAWInvasionMission.spawnDebug();
		} else if ("ragnar".equalsIgnoreCase(trimmed) || "ragnar_complex".equalsIgnoreCase(trimmed)
				|| "tt".equalsIgnoreCase(trimmed) || "tritachyon".equalsIgnoreCase(trimmed)) {
			result = SAWInvasionMission.spawnRagnar();
		} else {
			Console.showMessage("AnteWarInvade accepts pirates or ragnar. "
					+ SAWInvasionMission.describeOptions());
			return CommandResult.BAD_SYNTAX;
		}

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
