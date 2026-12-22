package antebellum.intel.saw;

import java.awt.Color;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseFactorTooltip;
import com.fs.starfarer.api.impl.campaign.intel.events.EventFactor;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator;
import com.fs.starfarer.api.util.Misc;

/**
 * Sector-wide devastation caused by the Second AI War, built like vanilla's SDDevastation: 0 to 500 in five levels.
 * Stages only post intel updates and set a global memory value for now; map changes will hang off notifyStageReached().
 */
public class SAWDevastationIntel extends BaseEventIntel {

	public static final int PROGRESS_MAX = 500;
	public static final int PROGRESS_1 = 100;
	public static final int PROGRESS_2 = 200;
	public static final int PROGRESS_3 = 300;
	public static final int PROGRESS_4 = 400;

	public static final String KEY = "$ante_sawDevastation_ref";
	/** Highest devastation level reached so far (0-5), kept after the war ends for endings and later content. */
	public static final String MEM_LEVEL = "$ante_saw_devastationLevel";

	public static enum Stage {
		START,
		LEVEL_1,
		LEVEL_2,
		LEVEL_3,
		LEVEL_4,
		FINAL,
	}

	public static SAWDevastationIntel get() {
		return (SAWDevastationIntel) Global.getSector().getMemoryWithoutUpdate().get(KEY);
	}

	public SAWDevastationIntel(TextPanelAPI text, boolean withIntelNotification) {
		super();
		Global.getSector().getMemoryWithoutUpdate().set(KEY, this);
		setup();
		Global.getSector().getIntelManager().addIntel(this, !withIntelNotification, text);
	}

	protected void setup() {
		factors.clear();
		stages.clear();

		setMaxProgress(PROGRESS_MAX);

		addStage(Stage.START, 0);
		addStage(Stage.LEVEL_1, PROGRESS_1, StageIconSize.SMALL);
		addStage(Stage.LEVEL_2, PROGRESS_2, StageIconSize.MEDIUM);
		addStage(Stage.LEVEL_3, PROGRESS_3, StageIconSize.MEDIUM);
		addStage(Stage.LEVEL_4, PROGRESS_4, StageIconSize.MEDIUM);
		addStage(Stage.FINAL, PROGRESS_MAX, StageIconSize.LARGE);

		addFactor(new SAWMonthlyFactor("War attrition",
				"Placeholder. Every month of war costs ships, crews, convoys and infrastructure across the Sector.", 10));
	}

	protected Object readResolve() {
		return this;
	}

	@Override
	protected void notifyEnded() {
		super.notifyEnded();
		Global.getSector().getMemoryWithoutUpdate().unset(KEY);
	}

	@Override
	protected void notifyStageReached(EventStageData stage) {
		int level = ((Stage) stage.id).ordinal();
		int prev = (int) Global.getSector().getMemoryWithoutUpdate().getFloat(MEM_LEVEL);
		if (level > prev) Global.getSector().getMemoryWithoutUpdate().set(MEM_LEVEL, level);
		// Planned (Second AI War design): thresholds before LEVEL_1 flip Garnir/Donn to pirates;
		// LEVEL_1 (~100) razes Hanan Pacha; further stages change faction/destruction on other worlds.
	}

	@Override
	protected void addBulletPoints(TooltipMakerAPI info, ListInfoMode mode, boolean isUpdate, Color tc, float initPad) {
		if (addEventFactorBulletPoints(info, mode, isUpdate, tc, initPad)) {
			return;
		}
		if (isUpdate && getListInfoParam() instanceof EventStageData) {
			EventStageData esd = (EventStageData) getListInfoParam();
			if (esd.id == Stage.LEVEL_1) {
				info.addPara("The war is beginning to leave its mark on the Sector.", tc, initPad);
			} else if (esd.id == Stage.LEVEL_2) {
				info.addPara("Losses to fleets, convoys and worlds are mounting.", tc, initPad);
			} else if (esd.id == Stage.LEVEL_3) {
				info.addPara("Devastation is spreading across the core worlds.", tc, initPad);
			} else if (esd.id == Stage.LEVEL_4) {
				info.addPara("Both powers have been crippled by the war.", tc, initPad);
			} else if (esd.id == Stage.FINAL) {
				info.addPara("The Sector lies in ruin.", tc, initPad);
			}
		}
	}

	@Override
	public void addStageDescriptionText(TooltipMakerAPI info, float width, Object stageId) {
		EventStageData stage = getDataFor(stageId);
		if (stage == null) return;
		if (isStageActiveAndLast(stageId)) {
			addStageDesc(info, stageId, 0f);
		}
	}

	public void addStageDesc(TooltipMakerAPI info, Object stageId, float initPad) {
		if (stageId == Stage.START) {
			info.addPara("The war is young. Its battles are fought far from most worlds, and its costs are counted "
					+ "in ledgers rather than in graves.", initPad);
		} else if (stageId == Stage.LEVEL_1) {
			info.addPara("Hyperwave relays fall silent, convoys run late or not at all, and the casualty lists on the "
					+ "news-holos grow longer every week.", initPad);
		} else if (stageId == Stage.LEVEL_2) {
			info.addPara("Raiders burn freighters in every lane. Shipyards work around the clock to replace losses, "
					+ "and worlds caught near the front learn to sleep in shelters.", initPad);
		} else if (stageId == Stage.LEVEL_3) {
			info.addPara("Whole systems have been stripped of fleets and stations. Refugees crowd the spaceports of "
					+ "neutral worlds, and once-loyal colonies quietly stop answering their masters' calls.", initPad);
		} else if (stageId == Stage.LEVEL_4) {
			info.addPara("Both powers are bleeding out. Desperate commanders speak openly of weapons that were never "
					+ "meant to be used, and no one is certain any more who still holds them.", initPad);
		} else if (stageId == Stage.FINAL) {
			info.addPara("The Sector lies in ruin. Whoever wins will rule over ash, and the survivors are already "
					+ "asking what there is left to fight over.", initPad);
		}
	}

	@Override
	public TooltipCreator getStageTooltipImpl(Object stageId) {
		final EventStageData esd = getDataFor(stageId);
		if (esd == null) return null;
		return new BaseFactorTooltip() {
			@Override
			public void createTooltip(TooltipMakerAPI tooltip, boolean expanded, Object tooltipParam) {
				float opad = 10f;
				if (esd.id == Stage.START) {
					tooltip.addTitle("Opening Moves");
				} else if (esd.id == Stage.LEVEL_1) {
					tooltip.addTitle("First Losses");
				} else if (esd.id == Stage.LEVEL_2) {
					tooltip.addTitle("Mounting Losses");
				} else if (esd.id == Stage.LEVEL_3) {
					tooltip.addTitle("Widespread Destruction");
				} else if (esd.id == Stage.LEVEL_4) {
					tooltip.addTitle("Crippled");
				} else if (esd.id == Stage.FINAL) {
					tooltip.addTitle("Ruin");
				}
				addStageDesc(tooltip, esd.id, opad);
				esd.addProgressReq(tooltip, opad);
			}
		};
	}

	@Override
	public String getIcon() {
		return Global.getSettings().getSpriteName("events", "sd_devastation");
	}

	@Override
	protected String getStageIconImpl(Object stageId) {
		EventStageData esd = getDataFor(stageId);
		if (esd == null) return null;
		return Global.getSettings().getSpriteName("events", "sd_devastation_" + ((Stage) esd.id).name());
	}

	@Override
	public Color getBarColor() {
		return Misc.interpolateColor(Misc.getNegativeHighlightColor(), Color.black, 0.25f);
	}

	@Override
	public boolean isEventProgressANegativeThingForThePlayer() {
		return true;
	}

	@Override
	protected String getName() {
		return "Second AI War - Devastation";
	}

	@Override
	public Set<String> getIntelTags(SectorMapAPI map) {
		Set<String> tags = super.getIntelTags(map);
		tags.add(Tags.INTEL_STORY);
		tags.add(Factions.HEGEMONY);
		tags.add(Factions.TRITACHYON);
		return tags;
	}

	@Override
	public boolean withMonthlyFactors() {
		return true;
	}

	@Override
	protected String getSoundForOneTimeFactorUpdate(EventFactor factor) {
		return null;
	}
}
