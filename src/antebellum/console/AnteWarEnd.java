package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SecondAIWar;

public class AnteWarEnd extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;
		SecondAIWar.end();
		Console.showMessage("The Second AI War event has been ended without a winner.");
		return CommandResult.SUCCESS;
	}
}
