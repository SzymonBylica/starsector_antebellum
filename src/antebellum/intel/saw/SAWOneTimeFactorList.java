package antebellum.intel.saw;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.EventFactor;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipLocation;

/**
 * Recent one-time factors, capped to a fixed height. The UI toolkit can scroll a
 * nested element created with {@code createUIElement(width, height, true)}.
 */
public class SAWOneTimeFactorList {

	/** About eight factor rows, plus the heading. Longer lists scroll inside this height. */
	public static final float MAX_HEIGHT = 220f;

	private SAWOneTimeFactorList() {
	}

	public static CustomPanelAPI build(CustomPanelAPI host, BaseEventIntel intel, float width,
			Color heading, Color headingBg, float opad) {
		CustomPanelAPI box = host.createCustomPanel(width, MAX_HEIGHT, null);
		TooltipMakerAPI scroll = box.createUIElement(width, MAX_HEIGHT, true);
		scroll.addSectionHeading("Recent one-time factors", heading, headingBg, Alignment.MID, opad)
				.getPosition().setXAlignOffset(0);

		float strW = 40f;
		scroll.beginTable2(intel.getFactionForUIColors(), 20f, false, false,
				"One-time factors", width - strW - 3f,
				"Progress", strW);

		List<EventFactor> reversed = new ArrayList<EventFactor>(intel.getFactors());
		Collections.reverse(reversed);
		for (EventFactor factor : reversed) {
			if (!factor.isOneTime()) continue;
			if (!factor.shouldShow(intel)) continue;

			String desc = factor.getDesc(intel);
			if (desc != null) {
				scroll.addRowWithGlow(Alignment.LMID, factor.getDescColor(intel), desc,
						Alignment.RMID, factor.getProgressColor(intel), factor.getProgressStr(intel));
				TooltipCreator t = factor.getMainRowTooltip(intel);
				if (t != null) {
					scroll.addTooltipToAddedRow(t, TooltipLocation.LEFT);
				}
			}
			factor.addExtraRows(scroll, intel);
		}

		scroll.addTable("None", -1, opad);
		scroll.getPrev().getPosition().setXAlignOffset(-5);
		box.addUIElement(scroll).inTL(0, 0);

		float content = scroll.getHeightSoFar();
		if (content < 1f) content = 1f;
		if (content < MAX_HEIGHT) {
			box.getPosition().setSize(width, content);
			scroll.getPosition().setSize(width, content);
		}
		return box;
	}
}
