package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.debug.AnteDebugUtils;
import antebellum.debug.AnteDebugUtils.DiploMode;

public class AnteDiplo extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		String mode = args.toLowerCase();
		if (mode.isEmpty()) {
			Console.showMessage("Usage: AnteDiplo friendly | hostile | normal");
			return CommandResult.BAD_SYNTAX;
		}
		DiploMode diplo;
		if ("friendly".equals(mode)) diplo = DiploMode.FRIENDLY;
		else if ("hostile".equals(mode)) diplo = DiploMode.HOSTILE;
		else if ("normal".equals(mode)) diplo = DiploMode.NORMAL;
		else return CommandResult.BAD_SYNTAX;
		AnteDebugUtils.setDiploMode(diplo, null);
		Console.showMessage("Diplomacy mode: " + AnteDebugUtils.getDiploMode() + ".");
		return CommandResult.SUCCESS;
	}
}