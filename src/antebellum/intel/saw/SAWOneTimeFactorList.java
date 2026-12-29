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
 * Recent one-time factors. The list stays scrollable and is clipped to five rows
 * so it cannot draw past the lower bound of its panel.
 */
public class SAWOneTimeFactorList {

	public static final int VISIBLE_LINES = 5;
	public static final float ROW_HEIGHT = 20f;
	public static final float HEADING_HEIGHT = 22f;
	/** Heading plus five factor rows. Longer lists scroll inside this height. */
	public static final float VIEW_HEIGHT = HEADING_HEIGHT + 10f + ROW_HEIGHT * VISIBLE_LINES + 8f;

	private SAWOneTimeFactorList() {
	}

	public static CustomPanelAPI build(CustomPanelAPI host, BaseEventIntel intel, float width,
			Color heading, Color headingBg, float opad) {
		CustomPanelAPI box = host.createCustomPanel(width, VIEW_HEIGHT, null);
		TooltipMakerAPI scroll = box.createUIElement(width, VIEW_HEIGHT, true);
		scroll.addSectionHeading("Recent one-time factors", heading, headingBg, Alignment.MID, opad)
				.getPosition().setXAlignOffset(-5f);

		float strW = 40f;
		scroll.beginTable2(intel.getFactionForUIColors(), ROW_HEIGHT, false, false,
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
		scroll.setHeightSoFar(VIEW_HEIGHT);
		box.addUIElement(scroll).inTL(0, 0);
		box.getPosition().setSize(width, VIEW_HEIGHT);
		scroll.getPosition().setSize(width, VIEW_HEIGHT);
		return box;
	}
}
