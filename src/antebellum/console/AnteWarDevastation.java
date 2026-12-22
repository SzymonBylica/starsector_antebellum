package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SecondAIWar;

/** AnteWarDevastation &lt;points&gt;: adds (or with a negative value removes) devastation. */
public class AnteWarDevastation extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		Integer points = parsePoints(args);
		if (points == null || points == 0) return CommandResult.BAD_SYNTAX;
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;
		SecondAIWar.addDevastation(points, null);
		Console.showMessage(SecondAIWar.getStatus());
		return CommandResult.SUCCESS;
	}
}
