package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWCommerceRaidMission;

/**
 * AnteWarCommerce [target] [source]: spawn a Tri-Tachyon commerce raid.
 * Empty args list the targets and sources. "random" picks a weighted target and a source.
 * The command can be run again while raids are active, including to the same system, up to 10 raids.
 */
public class AnteWarCommerce extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if (trimmed.isEmpty() || "list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarCommerce <system> [source]. " + SAWCommerceRaidMission.describeOptions());
			return CommandResult.SUCCESS;
		}

		String result = SAWCommerceRaidMission.spawn(trimmed);
		Console.showMessage(result);
		if (result != null && (result.contains("failed") || result.contains("did not match")
				|| result.contains("already active") || result.contains("The Second AI War")
				|| result.contains("is missing") || result.contains("is not a Tri-Tachyon")
				|| result.contains("Two source"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
