/*
 * IRIS -- Intelligent Roadway Information System
 * Copyright (C) 2013-2025  Minnesota Department of Transportation
 * Copyright (C) 2026       SRF Consulting Group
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

import java.awt.Color;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.TreeSet;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import us.mn.state.dot.sonar.client.TypeCache;
import us.mn.state.dot.tms.ActionPlan;
import us.mn.state.dot.tms.ActionPlanHelper;
import us.mn.state.dot.tms.Camera;
import us.mn.state.dot.tms.CameraPreset;
import us.mn.state.dot.tms.DeviceAction;
import us.mn.state.dot.tms.DeviceActionHelper;
import us.mn.state.dot.tms.DMS;
import us.mn.state.dot.tms.DMSHelper;
import us.mn.state.dot.tms.GateArm;
import us.mn.state.dot.tms.GateArmHelper;
import us.mn.state.dot.tms.GateArmInterlock;
import us.mn.state.dot.tms.GateArmState;
import us.mn.state.dot.tms.GeoLoc;
import us.mn.state.dot.tms.GeoLocHelper;
import us.mn.state.dot.tms.Hashtags;
import us.mn.state.dot.tms.MsgPattern;
import us.mn.state.dot.tms.PlanPhase;
import us.mn.state.dot.tms.PlanPhaseHelper;
import us.mn.state.dot.tms.SignMessage;
import us.mn.state.dot.tms.SignMessageHelper;
import us.mn.state.dot.tms.SystemAttrEnum;
import us.mn.state.dot.tms.client.MapTab;
import us.mn.state.dot.tms.client.Session;
import us.mn.state.dot.tms.client.camera.StreamPanel;
import us.mn.state.dot.tms.client.camera.VideoRequest;
import static us.mn.state.dot.tms.client.camera.VideoRequest.Size.MEDIUM;
import static us.mn.state.dot.tms.client.camera.VideoRequest.Size.THUMBNAIL;
import us.mn.state.dot.tms.client.proxy.ProxySelectionListener;
import us.mn.state.dot.tms.client.proxy.ProxySelectionModel;
import us.mn.state.dot.tms.client.proxy.ProxyView;
import us.mn.state.dot.tms.client.proxy.ProxyWatcher;
import us.mn.state.dot.tms.client.proxy.SwingProxyAdapter;
import us.mn.state.dot.tms.client.widget.IAction;
import us.mn.state.dot.tms.client.widget.IPanel;
import static us.mn.state.dot.tms.client.widget.Widgets.UI;
import us.mn.state.dot.tms.utils.I18N;
import us.mn.state.dot.tms.utils.MultiString;

/**
 * GateArmDispatcher is a GUI component for deploying gate arms.
 *
 * @author Douglas Lau
 * @author John L. Stanley - SRF Consulting
 */
public class GateArmDispatcher extends IPanel {

	/** Color of the offline note in the confirmation dialog (dark
	 * orange, readable on the dialog background) */
	static private final String OFFLINE_COLOR = "#B34700";

	/** Max arms to display on dispatcher */
	static private final int MAX_ARMS = 6;

	/** SONAR session */
	private final Session session;

	/** Action plan selection model */
	private final ProxySelectionModel<ActionPlan> sel_mdl;

	/** Gate arm selection model */
	private final ProxySelectionModel<GateArm> ga_sel_mdl;

	/** Name label */
	private final JLabel name_lbl = createValueLabel();

	/** Location label */
	private final JLabel location_lbl = createValueLabel();

	/** First warning DMS */
	private final WarningDms warn_dms_1;

	/** Second warning DMS */
	private final WarningDms warn_dms_2;

	/** Main stream panel */
	private final StreamPanel stream_pnl;

	/** Thumbnail stream panel */
	private final StreamPanel thumb_pnl;

	/** Swap video streams */
	private boolean swap_streams = false;

	/** Action to swap main / thumbnail stream panels */
	private final IAction swap_act = new IAction("gate.arm.stream.swap") {
		protected void doActionPerformed(ActionEvent e) {
			swap_streams = !swap_streams;
			updateCameraStreams();
		}
	};

	/** Gate arms */
	private final GateArm[] gate_arm = new GateArm[MAX_ARMS];

	/** Gate arm labels */
	private final JLabel[] gate_lbl = new JLabel[MAX_ARMS];

	/** Gate arm state labels */
	private final JLabel[] state_lbl = new JLabel[MAX_ARMS];

	/** Interlock labels */
	private final JLabel[] ilock_lbl = new JLabel[MAX_ARMS];

	/** Action to open the gate arm */
	private final IAction open_act = new IAction("gate.arm.open") {
		protected void doActionPerformed(ActionEvent e) {
			requestPhase(this, PlanPhase.GATE_ARM_OPEN,
				SystemAttrEnum.GATE_CONFIRM_OPEN,
				"gate.arm.confirm.open");
		}
	};

	/** Action to set gate arm "change" */
	private final IAction change_act = new IAction(
		"gate.arm.change")
	{
		protected void doActionPerformed(ActionEvent e) {
			requestPhase(this, PlanPhase.GATE_ARM_CHANGE,
				SystemAttrEnum.GATE_CONFIRM_CHANGE,
				"gate.arm.confirm.change");
		}
	};

	/** Action to close the gate arm */
	private final IAction close_act = new IAction("gate.arm.close") {
		protected void doActionPerformed(ActionEvent e) {
			requestPhase(this, PlanPhase.GATE_ARM_CLOSED,
				SystemAttrEnum.GATE_CONFIRM_CLOSE,
				"gate.arm.confirm.close");
		}
	};

	/** Request an action plan phase, asking the operator to confirm
	 * first when the system attribute says so.
	 * @param act Button action, which must still be enabled after the
	 *            dialog closes.
	 * @param n Name of the requested phase.
	 * @param confirm System attribute which enables the dialog.
	 * @param title I18n key of the dialog title. */
	private void requestPhase(IAction act, String n,
		SystemAttrEnum confirm, String title)
	{
		ActionPlan ap = selected;
		PlanPhase pp = PlanPhaseHelper.lookup(n);
		if (ap == null || pp == null)
			return;
		if (confirm.getBoolean()) {
			PlanPhase before = ap.getPhase();
			if (!confirmPhase(ap, pp, title))
				return;
			// Another operator (or the server) may have changed
			// the plan while the dialog was open
			if (ap != selected || ap.getPhase() != before ||
			    !act.isEnabled())
			{
				JOptionPane.showMessageDialog(this,
					I18N.get("gate.arm.confirm.changed"),
					I18N.get(title) + ": " + ap.getName(),
					JOptionPane.WARNING_MESSAGE);
				return;
			}
		}
		ap.setPhase(pp);
	}

	/** Show the confirmation dialog for a phase change.
	 * @return true if the operator pressed Yes. */
	private boolean confirmPhase(ActionPlan ap, PlanPhase pp,
		String title)
	{
		StringBuilder sb = new StringBuilder("<html>");
		sb.append(html(I18N.get("gate.arm.confirm.ask")));
		sb.append("<ul>");
		for (String item: listChanges(ap, pp)) {
			sb.append("<li>");
			sb.append(item);
			sb.append("</li>");
		}
		sb.append("</ul></html>");
		Object[] options = {
			I18N.get("gate.arm.confirm.yes"),
			I18N.get("gate.arm.confirm.no")
		};
		// No is the default, so Enter and Esc both cancel
		return JOptionPane.showOptionDialog(this, sb.toString(),
			I18N.get(title) + ": " + ap.getName(),
			JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE,
			null, options, options[1]) == JOptionPane.YES_OPTION;
	}

	/** List what a phase change will do to the plan's devices.
	 * Like the server's device action job, gate arms with a device
	 * action in the phase open and the plan's other arms close; each
	 * DMS shows the pattern of its highest priority action in the
	 * phase, or is blanked.  Devices already in that state are listed
	 * with "leave" wording, and offline devices are marked in orange.
	 * @return List items, already escaped for HTML. */
	private ArrayList<String> listChanges(ActionPlan ap, PlanPhase pp) {
		ArrayList<DeviceAction> acts = new ArrayList<DeviceAction>();
		HashSet<String> tags = new HashSet<String>();
		Iterator<DeviceAction> it = DeviceActionHelper.iterator(ap);
		while (it.hasNext()) {
			DeviceAction da = it.next();
			if (da.getPhase() == pp) {
				acts.add(da);
				tags.add(da.getHashtag());
			}
		}
		ArrayList<String> items = new ArrayList<String>();
		for (GateArm ga: ActionPlanHelper.findGateArms(ap)) {
			boolean open = new Hashtags(ga.getNotes())
				.containsAny(tags);
			GateArmState st = GateArmState.fromOrdinal(
				ga.getArmState());
			String key;
			if (open) {
				key = (st == GateArmState.OPEN)
				    ? "gate.arm.confirm.arm.leave.open"
				    : "gate.arm.confirm.arm.open";
			} else {
				key = (st == GateArmState.CLOSED)
				    ? "gate.arm.confirm.arm.leave.closed"
				    : "gate.arm.confirm.arm.close";
			}
			items.add(item(String.format(I18N.get(key),
				ga.getName()), st == GateArmState.UNKNOWN));
		}
		for (DMS dms: ActionPlanHelper.findDms(ap)) {
			Hashtags dt = new Hashtags(dms.getNotes());
			DeviceAction best = null;
			for (DeviceAction da: acts) {
				if (dt.contains(da.getHashtag()) && (best == null
				 || da.getMsgPriority() > best.getMsgPriority()))
					best = da;
			}
			MsgPattern pat = (best != null)
				? best.getMsgPattern()
				: null;
			SignMessage sm = dms.getMsgCurrent();
			boolean off = DMSHelper.isOffline(dms);
			if (pat != null) {
				String key = isShowing(sm, pat)
				    ? "gate.arm.confirm.dms.leave.show"
				    : "gate.arm.confirm.dms.show";
				items.add(item(String.format(I18N.get(key),
					pat.getName(), dms.getName()), off));
			} else {
				String key = SignMessageHelper.isBlank(sm)
				    ? "gate.arm.confirm.dms.leave.blank"
				    : "gate.arm.confirm.dms.blank";
				items.add(item(String.format(I18N.get(key),
					dms.getName()), off));
			}
		}
		return items;
	}

	/** Make one HTML list item, with an orange note if the device
	 * is offline */
	static private String item(String text, boolean offline) {
		return offline
		      ? html(text) + " <font color=\"" + OFFLINE_COLOR +
		        "\">" + html(I18N.get("gate.arm.confirm.offline")) +
		        "</font>"
		      : html(text);
	}

	/** Check if a sign message already shows a message pattern */
	static private boolean isShowing(SignMessage sm, MsgPattern pat) {
		if (sm == null || pat.getMulti() == null)
			return false;
		String cur = new MultiString(sm.getMulti()).normalize()
			.toString();
		String want = new MultiString(pat.getMulti()).normalize()
			.toString();
		return cur.equals(want);
	}

	/** Escape text for an HTML label */
	static private String html(String t) {
		return t.replace("&", "&amp;").replace("<", "&lt;")
			.replace(">", "&gt;");
	}

	/** Proxy watcher */
	private final ProxyWatcher<ActionPlan> watcher;

	/** Action plan view */
	private final ProxyView<ActionPlan> plan_view =
		new ProxyView<ActionPlan>()
	{
		public void enumerationComplete() { }
		public void update(ActionPlan ap, String a) {
			selected = ap;
			updateAttribute(ap, a);
		}
		public void clear() {
			selected = null;
			clearSelected();
		}
	};

	/** Currently selected action plan */
	private ActionPlan selected;

	/** Gate plan selection listener */
	private final ProxySelectionListener sel_listener =
		new ProxySelectionListener()
	{
		public void selectionChanged() {
			watcher.setProxy(sel_mdl.getSingleSelection());
		}
	};

	/** Gate arm selection listener */
	private final ProxySelectionListener ga_sel_listener =
		new ProxySelectionListener()
	{
		public void selectionChanged() {
			GateArm ga = ga_sel_mdl.getSingleSelection();
			if (ga != null) {
				Hashtags tags = new Hashtags(ga.getNotes());
				for (DeviceAction da:
					 DeviceActionHelper.find(tags))
				{
					sel_mdl.setSelected(da.getActionPlan());
					break;
				}
			}
		}
	};

	/** Gate arm proxy listener */
	private final SwingProxyAdapter<GateArm> ga_listener =
		new SwingProxyAdapter<GateArm>()
	{
		@Override
		protected void proxyChangedSwing(GateArm ga, String a) {
			boolean ch = false;
			for (int i = 0; i < MAX_ARMS; i++)
				ch |= (ga == gate_arm[i]);
			if (ch && (null == a || "styles".equals(a) ||
			    "armState".equals(a) || "interlock".equals(a) ||
			    "errorFlags".equals(a) || "statusFlags".equals(a)))
				updateGateArms();
		}
	};

	/** Create a new gate arm dispatcher */
	public GateArmDispatcher(Session s) {
		session = s;
		TypeCache<GateArm> c = s.getSonarState().getGateArms();
		c.addProxyListener(ga_listener);
		TypeCache<ActionPlan> cache =
			s.getSonarState().getActionPlans();
		watcher = new ProxyWatcher<ActionPlan>(cache, plan_view, true);
		warn_dms_1 = new WarningDms(session);
		warn_dms_2 = new WarningDms(session);
		sel_mdl = s.getGatePlanManager().getSelectionModel();
		ga_sel_mdl = s.getGateArmManager().getSelectionModel();
		stream_pnl = createStreamPanel(MEDIUM);
		thumb_pnl = createStreamPanel(THUMBNAIL);
		for (int i = 0; i < MAX_ARMS; i++) {
			gate_lbl[i] = new JLabel();
			state_lbl[i] = createValueLabel();
			ilock_lbl[i] = new JLabel();
			// Make labels opaque to allow setting background color
			state_lbl[i].setOpaque(true);
			ilock_lbl[i].setOpaque(true);
		}
	}

	/** Initialize the widgets on the panel */
	@Override
	public void initialize() {
		super.initialize();
		setTitle(I18N.get("gate.arm.selected"));
		add("action.plan.name");
		add(name_lbl);
		add("location");
		add(location_lbl, Stretch.LAST);
		add(createStreamsBox(), Stretch.FULL);
		add(gate_lbl[0], Stretch.NONE);
		add(state_lbl[0], Stretch.NONE);
		add(ilock_lbl[0]);
		add(gate_lbl[3], Stretch.NONE);
		add(state_lbl[3], Stretch.NONE);
		add(ilock_lbl[3]);
		add(new JButton(open_act), Stretch.LAST);
		add(gate_lbl[1], Stretch.NONE);
		add(state_lbl[1], Stretch.NONE);
		add(ilock_lbl[1]);
		add(gate_lbl[4], Stretch.NONE);
		add(state_lbl[4], Stretch.NONE);
		add(ilock_lbl[4]);
		add(new JButton(change_act), Stretch.LAST);
		add(gate_lbl[2], Stretch.NONE);
		add(state_lbl[2], Stretch.NONE);
		add(ilock_lbl[2]);
		add(gate_lbl[5], Stretch.NONE);
		add(state_lbl[5], Stretch.NONE);
		add(ilock_lbl[5]);
		add(new JButton(close_act), Stretch.LAST);
		watcher.initialize();
		warn_dms_1.initialize();
		warn_dms_2.initialize();
		clearSelected();
		sel_mdl.addProxySelectionListener(sel_listener);
		ga_sel_mdl.addProxySelectionListener(ga_sel_listener);
	}

	/** Create streams box */
	private Box createStreamsBox() {
		Box vb = Box.createVerticalBox();
		vb.add(Box.createVerticalGlue());
		vb.add(warn_dms_1.pix_pnl);
		vb.add(Box.createVerticalStrut(UI.hgap));
		vb.add(warn_dms_2.pix_pnl);
		vb.add(Box.createVerticalStrut(UI.hgap));
		vb.add(thumb_pnl);
		vb.add(Box.createVerticalStrut(UI.hgap));
		vb.add(new JButton(swap_act));
		vb.add(Box.createVerticalGlue());
		Box b = Box.createHorizontalBox();
		b.add(stream_pnl);
		b.add(Box.createHorizontalStrut(UI.hgap));
		b.add(vb);
		return b;
	}

	/** Create a stream panel */
	private StreamPanel createStreamPanel(VideoRequest.Size sz) {
		VideoRequest vr = new VideoRequest(session.getProperties(), sz);
		vr.setSonarSessionId(session.getSessionId());
		return new StreamPanel(vr);
	}

	/** Dispose of the dispatcher */
	@Override
	public void dispose() {
		warn_dms_1.dispose();
		warn_dms_2.dispose();
		watcher.dispose();
		sel_mdl.removeProxySelectionListener(sel_listener);
		ga_sel_mdl.removeProxySelectionListener(ga_sel_listener);
		stream_pnl.dispose();
		thumb_pnl.dispose();
		clearSelected();
		super.dispose();
	}

	/** Update one (or all) attribute(s) on the form.
	 * @param ap The newly selected action plan.  May not be null.
	 * @param a Attribute to update, null for all attributes. */
	private void updateAttribute(ActionPlan ap, String a) {
		if (null == a) {
			swap_streams = false;
			updateActionPlan(ap);
		}
		if (null == a || a.equals("phase"))
			updateButtons(ap);
	}

	/** Update the action plan */
	private void updateActionPlan(ActionPlan ap) {
		name_lbl.setText(ap.getName());
		TreeSet<GateArm> arms = ActionPlanHelper.findGateArms(ap);
		gate_arm[0] = arms.pollFirst();
		gate_arm[1] = arms.pollFirst();
		gate_arm[2] = arms.pollFirst();
		gate_arm[3] = arms.pollFirst();
		gate_arm[4] = arms.pollFirst();
		gate_arm[5] = arms.pollFirst();
		updateGateArms();
		GateArm ga = gate_arm[0];
		GeoLoc loc = (ga != null) ? ga.getGeoLoc() : null;
		location_lbl.setText(
			(loc != null) ? GeoLocHelper.getLocation(loc) : " "
		);
		TreeSet<DMS> signs = ActionPlanHelper.findDms(ap);
		warn_dms_1.setSelected(signs.pollFirst());
		warn_dms_2.setSelected(signs.pollFirst());
		updateCameraStreams();
	}

	/** Update camera streams */
	private void updateCameraStreams() {
		Camera c0 = null;
		Camera c1 = null;
		for (int i = 0; i < 6; i++) {
			GateArm ga = gate_arm[i];
			if (ga != null) {
				CameraPreset cp = ga.getPreset();
				if (cp != null) {
					Camera c = cp.getCamera();
					if (c != null) {
						if (c0 == null)
							c0 = c;
						else {
							c1 = c;
							break;
						}
					}
				}
			}
		}
		if (swap_streams) {
			stream_pnl.setCamera(c1);
			thumb_pnl.setCamera(c0);
		} else {
			stream_pnl.setCamera(c0);
			thumb_pnl.setCamera(c1);
		}
		swap_act.setEnabled(c0 != null && c1 != null);
	}

	/** Update the button enabled states */
	private void updateButtons(ActionPlan ap) {
		boolean e = session.isWritePermitted(ap, "phase");
		boolean has_signs = ActionPlanHelper.countDms(ap) > 0;
		PlanPhase pp = ap.getPhase();
		boolean is_open = (pp != null) &&
			PlanPhase.GATE_ARM_OPEN.equals(pp.getName());
		boolean is_change = (pp != null) &&
			PlanPhase.GATE_ARM_CHANGE.equals(pp.getName());
		boolean is_closed = (pp != null) &&
			PlanPhase.GATE_ARM_CLOSED.equals(pp.getName());
		open_act.setEnabled(e &&
			(is_change || (is_closed && !has_signs)));
		change_act.setEnabled(e &&
			(has_signs && (is_open || is_closed)));
		close_act.setEnabled(e &&
			(is_change || (is_open && !has_signs)));
	}

	/** Clear selected action plan */
	private void clearSelected() {
		swap_act.setEnabled(false);
		open_act.setEnabled(false);
		change_act.setEnabled(false);
		close_act.setEnabled(false);
		swap_streams = false;
		stream_pnl.setCamera(null);
		thumb_pnl.setCamera(null);
		name_lbl.setText("");
		location_lbl.setText("");
		warn_dms_1.setSelected(null);
		warn_dms_2.setSelected(null);
		for (int i = 0; i < MAX_ARMS; i++)
			gate_arm[i] = null;
		updateGateArms();
	}

	/** Update gate arm widgets */
	private void updateGateArms() {
		for (int i = 0; i < MAX_ARMS; i++) {
			GateArm ga = gate_arm[i];
			StateStyle ss = new StateStyle(ga);
			state_lbl[i].setForeground(ss.foreground());
			state_lbl[i].setBackground(ss.background());
			state_lbl[i].setText(ss.text());
			state_lbl[i].setToolTipText(
				GateArmTheme.getStatusToolTip(ga));
			if (ga != null) {
				gate_lbl[i].setText(ga.getName());
				InterlockStyle st = new InterlockStyle(
					ga.getInterlock());
				ilock_lbl[i].setForeground(st.foreground());
				ilock_lbl[i].setBackground(st.background());
				ilock_lbl[i].setBorder(BorderFactory
					.createLineBorder(Color.BLACK));
				ilock_lbl[i].setText(st.text());
			} else {
				gate_lbl[i].setText(" ");
				ilock_lbl[i].setForeground(null);
				ilock_lbl[i].setBackground(null);
				ilock_lbl[i].setBorder(null);
				ilock_lbl[i].setText(" ");
			}
		}
		MapTab tab = session.lookupTab("gate_arm");
		if (tab instanceof GateArmTab) {
			GateArmTab ga_tab = (GateArmTab) tab;
			ga_tab.updateCounts();
		}
	}
}
