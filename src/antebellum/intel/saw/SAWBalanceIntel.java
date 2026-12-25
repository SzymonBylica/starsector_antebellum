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
 * "Who is winning" meter for the Second AI War, built like vanilla's SDResolution: a two-sided bar where 0 is a
 * Tri-Tachyon victory and 500 a Hegemony victory, with a last-ditch threshold near each end. For now the thresholds
 * only post intel updates and set global memory flags; reaching either end finishes the war event.
 */
public class SAWBalanceIntel extends BaseEventIntel {

	public static final int TRITACHYON_VICTORY = 0;
	public static final int HEGEMONY_DESPERATE = 80;
	public static final int TRITACHYON_CLOSE = 100;
	public static final int TRITACHYON_ADVANTAGE = 200;
	public static final int HEGEMONY_ADVANTAGE = 300;
	public static final int TRITACHYON_DESPERATE = 320;
	public static final int HEGEMONY_CLOSE = 400;
	public static final int HEGEMONY_VICTORY = 500;
	public static final int START = 200;
	/** Previous bar, kept so a save from the 0-400 war can be stretched onto the new scale. */
	public static final int PREVIOUS_HEGEMONY_VICTORY = 400;
	/** Older bar, before victory conditions were doubled from 200 to 400. */
	public static final int ORIGINAL_HEGEMONY_VICTORY = 200;

	public static final String KEY = "$ante_sawBalance_ref";
	public static final String MEM_HEGEMONY_DESPERATE = "$ante_saw_hegemonyDesperate";
	public static final String MEM_TRITACHYON_DESPERATE = "$ante_saw_tritachyonDesperate";

	/** Order must follow progress, since BaseEventIntel compares stage ordinals. */
	public static enum Stage {
		TRITACHYON_VICTORY,
		HEGEMONY_DESPERATE,
		TRITACHYON_CLOSE,
		TRITACHYON_ADVANTAGE,
		HEGEMONY_ADVANTAGE,
		TRITACHYON_DESPERATE,
		HEGEMONY_CLOSE,
		HEGEMONY_VICTORY,
	}

	public static SAWBalanceIntel get() {
		return (SAWBalanceIntel) Global.getSector().getMemoryWithoutUpdate().get(KEY);
	}

	protected boolean hegemonyDesperate = false;
	protected boolean tritachyonDesperate = false;
	protected boolean hegemonyWon = false;
	protected boolean tritachyonWon = false;

	public SAWBalanceIntel(TextPanelAPI text, boolean withIntelNotification) {
		super();
		Global.getSector().getMemoryWithoutUpdate().set(KEY, this);
		setup();
		Global.getSector().getIntelManager().addIntel(this, !withIntelNotification, text);
	}

	protected void setup() {
		factors.clear();
		stages.clear();

		setMaxProgress(HEGEMONY_VICTORY);

		addStage(Stage.TRITACHYON_VICTORY, TRITACHYON_VICTORY, StageIconSize.LARGE);
		addStage(Stage.HEGEMONY_DESPERATE, HEGEMONY_DESPERATE, StageIconSize.MEDIUM);
		addStage(Stage.TRITACHYON_CLOSE, TRITACHYON_CLOSE, StageIconSize.SMALL);
		addStage(Stage.TRITACHYON_ADVANTAGE, TRITACHYON_ADVANTAGE, StageIconSize.SMALL);
		addStage(Stage.HEGEMONY_ADVANTAGE, HEGEMONY_ADVANTAGE, StageIconSize.SMALL);
		addStage(Stage.TRITACHYON_DESPERATE, TRITACHYON_DESPERATE, StageIconSize.MEDIUM);
		addStage(Stage.HEGEMONY_CLOSE, HEGEMONY_CLOSE, StageIconSize.SMALL);
		addStage(Stage.HEGEMONY_VICTORY, HEGEMONY_VICTORY, StageIconSize.LARGE);

		getDataFor(Stage.TRITACHYON_VICTORY).showIconIfFirstStage = true;
		for (Stage stage : Stage.values()) {
			EventStageData esd = getDataFor(stage);
			esd.keepIconBrightWhenLaterStageReached = true;
			esd.alwaysShowIconAtFullBrightness = true;
			// updates are sent from checkThresholds() instead, since this bar moves in both directions
			esd.sendIntelUpdateOnReaching = false;
		}

		addFactor(new SAWMonthlyFactor("Hegemony mobilization",
				"Placeholder. The Hegemony's numbers and logistics slowly push the war in its favor.", 3));
		addFactor(new SAWMonthlyFactor("Tri-Tachyon technological edge",
				"Placeholder. Tri-Tachyon's superior ships and fleet doctrine slowly push the war in its favor.", -3));

		setProgress(START);

		hegemonyWon = false;
		tritachyonWon = false;
	}

	protected Object readResolve() {
		adoptCurrentScale();
		return this;
	}

	/**
	 * A war saved on an older bar keeps its current score. The 0-200 bar is doubled onto the
	 * later numbers first. The 0-400 bar keeps the same score and only the Hegemony end moves to 500.
	 */
	public void adoptCurrentScale() {
		if (getMaxProgress() == HEGEMONY_VICTORY && hasAdvantageMarkers()) return;
		int saved = getProgress();
		boolean sameScale = getMaxProgress() == HEGEMONY_VICTORY;
		if (getMaxProgress() == ORIGINAL_HEGEMONY_VICTORY) {
			saved = saved * 2;
		} else if (!sameScale && getMaxProgress() != PREVIOUS_HEGEMONY_VICTORY) {
			return;
		}
		boolean wasHegemonyDesperate = hegemonyDesperate;
		boolean wasTritachyonDesperate = tritachyonDesperate;
		setup();
		if (sameScale) {
			hegemonyDesperate = wasHegemonyDesperate;
			tritachyonDesperate = wasTritachyonDesperate;
		} else {
			hegemonyDesperate = false;
			tritachyonDesperate = false;
		}
		setProgress(saved);
	}

	protected boolean hasAdvantageMarkers() {
		return getDataFor(Stage.TRITACHYON_CLOSE) != null
				&& getDataFor(Stage.TRITACHYON_ADVANTAGE) != null
				&& getDataFor(Stage.HEGEMONY_ADVANTAGE) != null
				&& getDataFor(Stage.HEGEMONY_CLOSE) != null;
	}

	@Override
	protected void notifyEnded() {
		super.notifyEnded();
		Global.getSector().getMemoryWithoutUpdate().unset(KEY);
	}

	@Override
	public void setProgress(int progress) {
		if (progress <= TRITACHYON_VICTORY) tritachyonWon = true;
		if (progress >= HEGEMONY_VICTORY) hegemonyWon = true;
		super.setProgress(progress);
	}

	@Override
	protected void advanceImpl(float amount) {
		super.advanceImpl(amount);
		checkThresholds(getTextPanelForStageChange());
	}

	/** Called every frame and right after debug adjustments, so changes made in a paused dialog apply at once. */
	public void checkThresholds(TextPanelAPI text) {
		if (isEnding() || isEnded()) return;

		if (hegemonyWon || tritachyonWon) {
			Stage stage = hegemonyWon ? Stage.HEGEMONY_VICTORY : Stage.TRITACHYON_VICTORY;
			String winner = hegemonyWon ? Factions.HEGEMONY : Factions.TRITACHYON;
			sendUpdateIfPlayerHasIntel(getDataFor(stage), text);
			SecondAIWar.finish(winner);
			return;
		}

		if (!hegemonyDesperate && progress <= HEGEMONY_DESPERATE) {
			hegemonyDesperate = true;
			Global.getSector().getMemoryWithoutUpdate().set(MEM_HEGEMONY_DESPERATE, true);
			sendUpdateIfPlayerHasIntel(getDataFor(Stage.HEGEMONY_DESPERATE), text);
		}
		if (!tritachyonDesperate && progress >= TRITACHYON_DESPERATE) {
			tritachyonDesperate = true;
			Global.getSector().getMemoryWithoutUpdate().set(MEM_TRITACHYON_DESPERATE, true);
			sendUpdateIfPlayerHasIntel(getDataFor(Stage.TRITACHYON_DESPERATE), text);
		}
	}

	@Override
	protected void addBulletPoints(TooltipMakerAPI info, ListInfoMode mode, boolean isUpdate, Color tc, float initPad) {
		if (addEventFactorBulletPoints(info, mode, isUpdate, tc, initPad)) {
			return;
		}
		if (isUpdate && getListInfoParam() instanceof EventStageData) {
			EventStageData esd = (EventStageData) getListInfoParam();
			if (esd.id == Stage.HEGEMONY_VICTORY) {
				info.addPara("The Hegemony declares victory", tc, initPad);
			} else if (esd.id == Stage.TRITACHYON_VICTORY) {
				info.addPara("Tri-Tachyon declares victory", tc, initPad);
			} else if (esd.id == Stage.HEGEMONY_DESPERATE) {
				info.addPara("The Hegemony prepares a last-ditch offensive", tc, initPad);
			} else if (esd.id == Stage.TRITACHYON_DESPERATE) {
				info.addPara("Tri-Tachyon prepares a last-ditch offensive", tc, initPad);
			}
		}
	}

	@Override
	public void addStageDescriptionText(TooltipMakerAPI info, float width, Object stageId) {
		EventStageData stage = getDataFor(stageId);
		if (stage == null) return;
		if (isStageActiveAndLast(stageId)) {
			info.addPara("Determines whether the Hegemony or Tri-Tachyon prevails in the war over the right to "
					+ "inspect for illegal AI development. Neither side can afford to lose, and neither can quite afford "
					+ "to win.", 0f);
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
				if (esd.id == Stage.HEGEMONY_VICTORY) {
					tooltip.addTitle("Hegemony Victory");
					tooltip.addPara("Tri-Tachyon submits to Hegemony inspections, and the Hegemony's claim to police "
							+ "the Sector goes unchallenged for a generation.", opad);
				} else if (esd.id == Stage.TRITACHYON_VICTORY) {
					tooltip.addTitle("Tri-Tachyon Victory");
					tooltip.addPara("The Hegemony abandons its demand for inspections, and the megacorporations learn "
							+ "that the Hegemony can be defied.", opad);
				} else if (esd.id == Stage.HEGEMONY_DESPERATE) {
					tooltip.addTitle("Hegemony Desperation");
					tooltip.addPara("With the war all but lost, the Hegemony will gamble on a last-ditch offensive "
							+ "against Tri-Tachyon's heartland.", opad);
				} else if (esd.id == Stage.TRITACHYON_DESPERATE) {
					tooltip.addTitle("Tri-Tachyon Desperation");
					tooltip.addPara("With the war all but lost, Tri-Tachyon will gamble on a last-ditch offensive "
							+ "against the Hegemony.", opad);
				} else if (esd.id == Stage.TRITACHYON_CLOSE) {
					tooltip.addTitle("Tri-Tachyon is close to victory");
				} else if (esd.id == Stage.TRITACHYON_ADVANTAGE) {
					tooltip.addTitle("Tri-Tachyon gains an advantage");
				} else if (esd.id == Stage.HEGEMONY_ADVANTAGE) {
					tooltip.addTitle("Hegemony gains an advantage");
				} else if (esd.id == Stage.HEGEMONY_CLOSE) {
					tooltip.addTitle("Hegemony is close to victory");
				}
				esd.addProgressReq(tooltip, opad);
			}
		};
	}

	@Override
	public String getIcon() {
		return Global.getSettings().getSpriteName("events", "ante_saw_balance");
	}

	@Override
	protected String getStageIconImpl(Object stageId) {
		EventStageData esd = getDataFor(stageId);
		if (esd == null) return null;
		if (esd.id == Stage.HEGEMONY_VICTORY) return Global.getSettings().getSpriteName("events", "ante_saw_hegemony");
		if (esd.id == Stage.TRITACHYON_VICTORY) return Global.getSettings().getSpriteName("events", "ante_saw_tritachyon");
		return Global.getSettings().getSpriteName("events", "ante_saw_desperate");
	}

	@Override
	public Color getBarColor() {
		Color color = Global.getSector().getFaction(Factions.HEGEMONY).getBaseUIColor();
		return Misc.interpolateColor(color, Color.black, 0.25f);
	}

	@Override
	protected String getName() {
		return "Second AI War";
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
	protected void notifyStageReached(EventStageData stage) {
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
