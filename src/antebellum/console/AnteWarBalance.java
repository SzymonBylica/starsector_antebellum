package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SecondAIWar;

/** AnteWarBalance &lt;points&gt;: positive toward a Hegemony victory, negative toward a Tri-Tachyon victory. */
public class AnteWarBalance extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		Integer points = parsePoints(args);
		if (points == null || points == 0) return CommandResult.BAD_SYNTAX;
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;
		SecondAIWar.addBalance(points, null);
		Console.showMessage(SecondAIWar.getStatus());
		return CommandResult.SUCCESS;
	}
}
