/*
 * IRIS -- Intelligent Roadway Information System
 * Copyright (C) 2026  SRF Consulting Group
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 */
package us.mn.state.dot.tms.client.gate;

import java.awt.Component;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import javax.swing.JOptionPane;
import us.mn.state.dot.tms.ActionPlan;
import us.mn.state.dot.tms.ActionPlanHelper;
import us.mn.state.dot.tms.DeviceAction;
import us.mn.state.dot.tms.DeviceActionHelper;
import us.mn.state.dot.tms.DMS;
import us.mn.state.dot.tms.DMSHelper;
import us.mn.state.dot.tms.DmsLock;
import us.mn.state.dot.tms.GateArm;
import us.mn.state.dot.tms.GateArmInterlock;
import us.mn.state.dot.tms.GateArmState;
import us.mn.state.dot.tms.Hashtags;
import us.mn.state.dot.tms.Incident;
import us.mn.state.dot.tms.IncidentHelper;
import us.mn.state.dot.tms.InvalidMsgException;
import us.mn.state.dot.tms.MsgPattern;
import us.mn.state.dot.tms.PlanPhase;
import us.mn.state.dot.tms.RasterBuilder;
import us.mn.state.dot.tms.SignMessage;
import us.mn.state.dot.tms.SignMessageHelper;
import us.mn.state.dot.tms.SignMsgPriority;
import us.mn.state.dot.tms.SignMsgSource;
import us.mn.state.dot.tms.SystemAttrEnum;
import us.mn.state.dot.tms.utils.I18N;
import us.mn.state.dot.tms.utils.MultiString;

/**
 * A dialog which asks the operator to confirm a phase change of a gate arm
 * action plan.  It lists what will happen to each gate arm and sign.
 *
 * @author John L. Stanley - SRF Consulting
 */
abstract public class GateArmConfirm {

	/** Color of the notes (dark orange, readable on the dialog
	 * background) */
	static private final String NOTE_COLOR = "#B34700";

	/** Background color of the warning banner (dark red, readable with
	 * white text) */
	static private final String BANNER_COLOR = "#B00000";

	/** Check if a phase change must be confirmed.
	 * @param ap Action plan.
	 * @return true if the gate_confirm system attribute is true and the
	 *         plan has any gate arms. */
	static public boolean isRequired(ActionPlan ap) {
		return SystemAttrEnum.GATE_CONFIRM.getBoolean() &&
		       !ActionPlanHelper.findGateArms(ap).isEmpty();
	}

	/** Parent component of the dialogs */
	private final Component parent;

	/** Action plan */
	private final ActionPlan plan;

	/** Requested phase */
	private final PlanPhase phase;

	/** Dialog title */
	private final String title;

	/** Create a new gate arm confirmation.
	 * @param c Parent component of the dialogs.
	 * @param ap Action plan.
	 * @param pp Requested phase.
	 * @param t Dialog title; the plan name is added to it. */
	protected GateArmConfirm(Component c, ActionPlan ap, PlanPhase pp,
		String t)
	{
		parent = c;
		plan = ap;
		phase = pp;
		title = t + ": " + ap.getName();
	}

	/** Check if the plan is still selected */
	abstract protected boolean isSelected();

	/** Check if the control for the phase change is still enabled */
	abstract protected boolean isEnabled();

	/** Ask the operator to confirm the phase change.
	 *
	 * The server does not perform the actions of an inactive plan, so
	 * its dialog only has a Cancel button.
	 *
	 * Another operator, a schedule or the devices themselves may change
	 * something while the dialog is open.  If the plan changed, nothing
	 * is done.  If something else would be sent to a device, or it has a
	 * new warning, the operator is asked again with the new list.
	 * @return true if the operator pressed Yes for the current list. */
	public boolean confirm() {
		if (!plan.getActive()) {
			showCancelOnly(inactiveMessage());
			return false;
		}
		PlanPhase before = plan.getPhase();
		Changes prev = null;
		Changes changes = listChanges(plan, phase);
		while (showConfirm(changes, prev)) {
			String msg = planChanged(before);
			if (msg != null) {
				JOptionPane.showMessageDialog(parent, msg,
					title, JOptionPane.WARNING_MESSAGE);
				return false;
			}
			prev = changes;
			changes = listChanges(plan, phase);
			if (!changes.needsReview(prev))
				return true;
		}
		return false;
	}

	/** Check if the plan changed while the dialog was open.
	 * @param before Phase of the plan when the dialog opened.
	 * @return Message for the operator, or null if nothing changed. */
	private String planChanged(PlanPhase before) {
		if (!isSelected())
			return I18N.get("gate.arm.confirm.changed.selected");
		if (!plan.getActive())
			return I18N.get("gate.arm.confirm.changed.inactive");
		PlanPhase now = plan.getPhase();
		if (now != before) {
			return String.format(
				I18N.get("gate.arm.confirm.changed.phase"),
				(now != null) ? now.getName() : "");
		}
		return isEnabled()
		      ? null
		      : I18N.get("gate.arm.confirm.changed.button");
	}

	/** Show the confirmation dialog.
	 *
	 * With the gate arm system disabled, a plan without signs has nothing
	 * to do, so the dialog only has a Cancel button.  A plan with signs
	 * can always be confirmed, even when no device would change, since
	 * its signs may only be reachable by going through this phase.
	 * @param changes What the phase change will do.
	 * @param prev List the operator already confirmed, but which is out
	 *             of date; null the first time.
	 * @return true if the operator pressed Yes. */
	private boolean showConfirm(Changes changes, Changes prev) {
		String msg = buildMessage(changes, prev);
		if (!changes.isAllowed()) {
			showCancelOnly(msg);
			return false;
		}
		int type = changes.disabled
			? JOptionPane.WARNING_MESSAGE
			: JOptionPane.QUESTION_MESSAGE;
		Object[] options = {
			I18N.get("gate.arm.confirm.yes"),
			I18N.get("gate.arm.confirm.no")
		};
		// No is the default, so Enter and Esc both cancel
		return JOptionPane.showOptionDialog(parent, msg, title,
			JOptionPane.YES_NO_OPTION, type, null, options,
			options[1]) == JOptionPane.YES_OPTION;
	}

	/** Show a warning dialog which only has a Cancel button */
	private void showCancelOnly(String msg) {
		Object[] cancel = { I18N.get("gate.arm.confirm.cancel") };
		JOptionPane.showOptionDialog(parent, msg, title,
			JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
			null, cancel, cancel[0]);
	}

	/** Build the HTML message for an inactive plan */
	static private String inactiveMessage() {
		return "<html>" +
			banner(I18N.get("gate.arm.confirm.inactive"),
			       I18N.get("gate.arm.confirm.inactive.detail")) +
			"</html>";
	}

	/** Build the HTML message of the confirmation dialog.
	 * @param changes What the phase change will do.
	 * @param prev Out of date list, or null.  Items which need another
	 *             review are shown in bold, and the others in plain
	 *             text (dialog text is normally all bold). */
	static private String buildMessage(Changes changes, Changes prev) {
		StringBuilder sb = new StringBuilder("<html>");
		if (changes.disabled)
			sb.append(disabledBanner(changes.any));
		if (prev != null) {
			sb.append("<b>");
			sb.append(html(I18N.get("gate.arm.confirm.review")));
			sb.append("</b><br><br>");
		}
		sb.append(html(I18N.get(changes.isAllowed()
			? "gate.arm.confirm.ask"
			: "gate.arm.confirm.nothing")));
		sb.append("<ul>");
		for (Item item: changes.items) {
			boolean plain = prev != null &&
				!item.needsReview(prev);
			sb.append(plain
				? "<li style=\"font-weight: normal\">"
				: "<li>");
			sb.append(item.text);
			sb.append("</li>");
		}
		sb.append("</ul>");
		if (changes.isAllowed() && !changes.any)
			sb.append(html(I18N.get("gate.arm.confirm.phase_only")));
		sb.append("</html>");
		return sb.toString();
	}

	/** Check if the gate arm system is disabled.  The server reports
	 * this in the interlock of each gate arm. */
	static private boolean isSystemDisabled(ActionPlan ap) {
		for (GateArm ga: ActionPlanHelper.findGateArms(ap)) {
			if (getInterlock(ga) == GateArmInterlock.SYSTEM_DISABLE)
				return true;
		}
		return false;
	}

	/** Get the interlock of a gate arm */
	static private GateArmInterlock getInterlock(GateArm ga) {
		return GateArmInterlock.fromOrdinal(ga.getInterlock());
	}

	/** Make the HTML banner for a disabled gate arm system.
	 * @param signs true if any signs will change, since they are not
	 *              affected. */
	static private String disabledBanner(boolean signs) {
		String detail = I18N.get("gate.arm.confirm.disabled.detail");
		if (signs) {
			detail += "  " +
				I18N.get("gate.arm.confirm.disabled.signs");
		}
		return banner(I18N.get("gate.arm.confirm.disabled"), detail) +
			"<br>";
	}

	/** Make an HTML warning banner */
	static private String banner(String heading, String detail) {
		return "<table width=\"100%\" cellpadding=\"6\" bgcolor=\"" +
			BANNER_COLOR + "\"><tr><td><font color=\"#FFFFFF\"><b>" +
			html(heading) +
			"</b><br>" +
			html(detail) +
			"</font></td></tr></table>";
	}

	/** What a phase change will do to one device */
	static private class Item {

		/** Gate arm or DMS */
		private final Object device;

		/** State the device will end up in */
		private final String target;

		/** Will anything be sent to the device? */
		private final boolean sends;

		/** Text, escaped for HTML */
		private final StringBuilder text;

		/** Warnings about the device */
		private final ArrayList<String> warnings =
			new ArrayList<String>();

		/** Create a new item */
		private Item(Object d, String tg, boolean s, String txt) {
			device = d;
			target = tg;
			sends = s;
			text = new StringBuilder(html(txt));
		}

		/** Add an orange note.
		 * @param note Text of the note, or null for none. */
		private void addNote(String note) {
			if (note != null)
				text.append(orange(note));
		}

		/** Add an orange note which the operator must see before the
		 * phase change.
		 * @param note Text of the note, or null for none. */
		private void addWarning(String note) {
			if (note != null) {
				addNote(note);
				warnings.add(note);
			}
		}

		/** Check if the operator needs to review the item again.  A
		 * device which finished what it was doing does not matter.
		 * @param prev List the operator already confirmed. */
		private boolean needsReview(Changes prev) {
			for (Item p: prev.items) {
				if (p.device == device) {
					return !target.equals(p.target) ||
					       (sends && !p.sends) ||
					       !p.warnings.containsAll(
							warnings);
				}
			}
			return true;
		}
	}

	/** What a phase change will do to the devices of a plan */
	static private class Changes {

		/** Items, one for each device */
		private final ArrayList<Item> items = new ArrayList<Item>();

		/** Will anything be sent to any device? */
		private boolean any = false;

		/** Add an item */
		private void add(Item item) {
			items.add(item);
			any |= item.sends;
		}

		/** Is the gate arm system disabled? */
		private boolean disabled = false;

		/** Does the plan have any signs? */
		private boolean has_signs = false;

		/** Check if the operator may confirm the phase change */
		private boolean isAllowed() {
			return has_signs || !disabled;
		}

		/** Check if the operator needs to review the list again.
		 * @param prev List the operator already confirmed. */
		private boolean needsReview(Changes prev) {
			if (disabled && !prev.disabled)
				return true;
			if (items.size() != prev.items.size())
				return true;
			for (Item item: items) {
				if (item.needsReview(prev))
					return true;
			}
			return false;
		}
	}

	/** List what a phase change will do to the plan's devices.
	 * Like the server's device action job, gate arms with a device
	 * action in the phase open and the plan's other arms close.  Devices
	 * already in that state (or moving to it) have "leave" or "continue"
	 * wording, and so do all gate arms while the gate arm system is
	 * disabled.  Offline devices, and gate arms which are moving the
	 * other way, have a fault or are blocked by an interlock, are marked
	 * in orange. */
	static private Changes listChanges(ActionPlan ap, PlanPhase pp) {
		HashSet<String> tags = new HashSet<String>();
		Iterator<DeviceAction> it = DeviceActionHelper.iterator(ap);
		while (it.hasNext()) {
			DeviceAction da = it.next();
			if (da.getPhase() == pp)
				tags.add(da.getHashtag());
		}
		Changes changes = new Changes();
		changes.disabled = isSystemDisabled(ap);
		for (GateArm ga: ActionPlanHelper.findGateArms(ap)) {
			boolean open = new Hashtags(ga.getNotes())
				.containsAny(tags);
			GateArmState st = GateArmState.fromOrdinal(
				ga.getArmState());
			boolean disabled = (getInterlock(ga) ==
				GateArmInterlock.SYSTEM_DISABLE);
			boolean sends = !disabled && (open
				? st != GateArmState.OPEN &&
				  st != GateArmState.OPENING
				: st != GateArmState.CLOSED &&
				  st != GateArmState.CLOSING);
			String key = leaveKey(st);
			if (sends) {
				key = open
				    ? "gate.arm.confirm.arm.open"
				    : "gate.arm.confirm.arm.close";
			}
			Item item = new Item(ga, open ? "open" : "closed", sends,
				String.format(I18N.get(key), ga.getName()));
			item.addWarning(stateNote(st));
			if (sends) {
				item.addNote(motionNote(st));
				item.addWarning(blockedNote(ga, open));
			}
			changes.add(item);
		}
		ArrayList<DeviceAction> acts = findMessages(ap, pp);
		for (DMS dms: ActionPlanHelper.findDms(ap)) {
			changes.has_signs = true;
			changes.add(createItem(dms, findResult(dms, acts, ap)));
		}
		return changes;
	}

	/** Get the I18n key for a gate arm which nothing will be sent to */
	static private String leaveKey(GateArmState st) {
		switch (st) {
		case OPENING:
			return "gate.arm.confirm.arm.leave.opening";
		case OPEN:
			return "gate.arm.confirm.arm.leave.open";
		case CLOSING:
			return "gate.arm.confirm.arm.leave.closing";
		case CLOSED:
			return "gate.arm.confirm.arm.leave.closed";
		default:
			return "gate.arm.confirm.leave.as_is";
		}
	}

	/** Make the item for one sign.
	 * @param dms Sign.
	 * @param res Message the server will choose for the sign. */
	static private Item createItem(DMS dms, SignResult res) {
		SignMessage sm = dms.getMsgCurrent();
		boolean blank = SignMessageHelper.isBlank(sm);
		// The server only sends a message if it's from a plan, or to
		// replace one from a plan
		boolean sent = res.sched || SignMsgSource.schedule.checkBit(
			SignMessageHelper.sourceBits(sm));
		boolean same = !res.live && isSameText(sm, res.multi);
		String n = dms.getName();
		String text;
		if (blank && (same || !sent)) {
			text = String.format(I18N.get(
				"gate.arm.confirm.dms.leave.blank"), n);
		} else if (same) {
			text = String.format(I18N.get(
				"gate.arm.confirm.dms.leave.show"),
				res.label, n);
		} else if (!sent) {
			text = String.format(I18N.get(
				"gate.arm.confirm.leave.as_is"), n);
		} else {
			text = (res.label != null)
			     ? String.format(I18N.get(
					"gate.arm.confirm.dms.show"),
					res.label, n)
			     : String.format(I18N.get(
					"gate.arm.confirm.dms.blank"), n);
		}
		String target = (same || sent)
			? res.label + ": " + res.multi
			: "as is";
		Item item = new Item(dms, target, sent && !same, text);
		if (DMSHelper.isOffline(dms))
			item.addWarning(I18N.get("gate.arm.confirm.offline"));
		if (res.live)
			item.addWarning(I18N.get("gate.arm.confirm.dms.live"));
		return item;
	}

	/** Message the server will choose for a sign */
	static private class SignResult {

		/** Description of the message, or null for blank */
		private final String label;

		/** MULTI string */
		private final String multi;

		/** Is it (or part of it) from an action plan? */
		private final boolean sched;

		/** Does it have tags which only the server can fill in, such
		 * as travel times or weather conditions? */
		private final boolean live;

		/** Create a new sign result */
		private SignResult(String lb, String ms, boolean s, boolean lv)
		{
			label = lb;
			multi = ms;
			sched = s;
			live = lv;
		}
	}

	/** Find the message the server will choose for a sign.
	 *
	 * This has the same rules as DMSImpl on the server.  A plan message
	 * and an operator message are combined if possible.  Otherwise, the
	 * plan message must have a higher priority to show.  A message which
	 * has too many failed pixels is replaced with a blank one.
	 * @param dms Sign.
	 * @param acts Messages of all active plans.
	 * @param ap Plan which is changing phase. */
	static private SignResult findResult(DMS dms,
		ArrayList<DeviceAction> acts, ActionPlan ap)
	{
		SignResult blank = new SignResult(null, "", false, false);
		RasterBuilder rb = DMSHelper.createRasterBuilder(dms);
		if (rb == null)
			return blank;
		DeviceAction da = findBest(dms, acts, rb);
		String sched = (da != null) ? getMulti(da) : null;
		boolean live = (da != null) && isLive(sched);
		DmsLock lk = new DmsLock(dms.getLock());
		String user = lk.optMulti();
		if (user != null && new MultiString(user).isBlank())
			user = null;
		String ol = I18N.get("gate.arm.confirm.dms.operator");
		if (da != null && user != null) {
			String ms = rb.combineMulti(sched, user);
			if (rb.isRasterizable(ms) && isValid(dms, ms)) {
				return new SignResult(String.format(I18N.get(
					"gate.arm.confirm.dms.both"),
					getLabel(da, ap), ol), ms, true, live);
			}
		}
		if (da != null && (user == null ||
		    da.getMsgPriority() > getPriority(lk)))
		{
			return (live || isValid(dms, sched))
			      ? new SignResult(getLabel(da, ap), sched, true,
					live)
			      : blank;
		}
		return (user != null && isValid(dms, user))
		      ? new SignResult(ol, user, false, false)
		      : blank;
	}

	/** Find all sign messages of active plans, as they will be after a
	 * phase change.
	 * @param ap Plan which is changing phase.
	 * @param pp New phase of the plan. */
	static private ArrayList<DeviceAction> findMessages(ActionPlan ap,
		PlanPhase pp)
	{
		ArrayList<DeviceAction> acts = new ArrayList<DeviceAction>();
		Iterator<DeviceAction> it = DeviceActionHelper.iterator();
		while (it.hasNext()) {
			DeviceAction da = it.next();
			ActionPlan p = da.getActionPlan();
			if (p != null && p.getActive() &&
			    da.getPhase() == ((p == ap) ? pp : p.getPhase()) &&
			    getMulti(da) != null)
				acts.add(da);
		}
		return acts;
	}

	/** Find the device action the server will choose for a sign.  It has
	 * the highest priority, then the last name, of the ones which fit.
	 * @return Device action, or null for none. */
	static private DeviceAction findBest(DMS dms,
		ArrayList<DeviceAction> acts, RasterBuilder rb)
	{
		Hashtags tags = new Hashtags(dms.getNotes());
		DeviceAction best = null;
		for (DeviceAction da: acts) {
			if (tags.contains(da.getHashtag()) &&
			    (best == null || isHigher(da, best)))
			{
				String ms = getMulti(da);
				if (isLive(ms) || rb.isRasterizable(ms))
					best = da;
			}
		}
		return best;
	}

	/** Check if the server prefers one device action to another */
	static private boolean isHigher(DeviceAction a, DeviceAction b) {
		int p = a.getMsgPriority() - b.getMsgPriority();
		return (p != 0) ? p > 0
		                : a.getName().compareTo(b.getName()) > 0;
	}

	/** Get the MULTI string of a device action.
	 * @return MULTI string, or null if it has no message. */
	static private String getMulti(DeviceAction da) {
		MsgPattern pat = da.getMsgPattern();
		if (pat == null || pat.getMulti() == null)
			return null;
		// The server removes this tag before sending
		String ms = pat.getMulti().trim().replace("[standby]", "");
		return (isLive(ms) || !new MultiString(ms).isBlank())
		      ? ms
		      : null;
	}

	/** Check if a MULTI string has tags which only the server can fill */
	static private boolean isLive(String ms) {
		MultiString multi = new MultiString(ms);
		return multi.isValid() && !multi.isValidMulti();
	}

	/** Check if a sign can display a message without too many failed
	 * pixels */
	static private boolean isValid(DMS dms, String ms) {
		try {
			SignMessageHelper.validate(dms, ms);
			return true;
		}
		catch (InvalidMsgException e) {
			return false;
		}
	}

	/** Get the priority of an operator message */
	static private int getPriority(DmsLock lk) {
		Incident inc = IncidentHelper.lookupByOriginal(
			lk.optIncident());
		SignMsgPriority mp = IncidentHelper.getPriority(inc);
		return ((mp != null) ? mp : SignMsgPriority.high_1).ordinal();
	}

	/** Get the description of a plan's message */
	static private String getLabel(DeviceAction da, ActionPlan ap) {
		return (da.getActionPlan() == ap)
		      ? String.format(I18N.get("gate.arm.confirm.dms.pattern"),
				da.getMsgPattern().getName())
		      : String.format(I18N.get("gate.arm.confirm.dms.plan"),
				da.getActionPlan().getName());
	}

	/** Get the note for a gate arm's state.
	 * @param st Gate arm state.
	 * @return Note, or null if the arm is online without a fault. */
	static private String stateNote(GateArmState st) {
		switch (st) {
		case UNKNOWN:
			return I18N.get("gate.arm.confirm.offline");
		case FAULT:
			return I18N.get("gate.arm.confirm.fault");
		default:
			return null;
		}
	}

	/** Get the note for a gate arm whose interlock blocks a move.
	 * An open or close interlock may clear when related gate arms move,
	 * so the arm might still move afterwards.
	 * @param ga Gate arm.
	 * @param open true to open the arm, false to close it.
	 * @return Note, or null if the move is allowed. */
	static private String blockedNote(GateArm ga, boolean open) {
		GateArmInterlock gai = getInterlock(ga);
		if (gai == null)
			return null;
		if (open) {
			return gai.isOpenAllowed()
			      ? null
			      : I18N.get("gate.arm.confirm.arm.deny_open");
		} else {
			return gai.isCloseAllowed()
			      ? null
			      : I18N.get("gate.arm.confirm.arm.deny_close");
		}
	}

	/** Get the note for a gate arm which will reverse.
	 * @param st Gate arm state.
	 * @return Note, or null if the arm is not moving. */
	static private String motionNote(GateArmState st) {
		switch (st) {
		case OPENING:
			return I18N.get("gate.arm.confirm.arm.opening");
		case CLOSING:
			return I18N.get("gate.arm.confirm.arm.closing");
		default:
			return null;
		}
	}

	/** Make an orange HTML note */
	static private String orange(String note) {
		return " <font color=\"" + NOTE_COLOR + "\">" +
			html(note) + "</font>";
	}

	/** Check if a sign message has the same text as a MULTI string */
	static private boolean isSameText(SignMessage sm, String ms) {
		if (SignMessageHelper.isBlank(sm))
			return new MultiString(ms).isBlank();
		String cur = new MultiString(sm.getMulti()).normalize()
			.toString();
		return cur.equals(new MultiString(ms).normalize().toString());
	}

	/** Escape text for an HTML label */
	static private String html(String t) {
		return t.replace("&", "&amp;").replace("<", "&lt;")
			.replace(">", "&gt;");
	}
}
