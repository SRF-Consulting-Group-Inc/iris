/*
 * IRIS -- Intelligent Roadway Information System
 * Copyright (C) 2011-2016  Minnesota Department of Transportation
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
package us.mn.state.dot.tms.client.schedule;

import java.awt.event.ActionEvent;
import javax.swing.Action;
import javax.swing.JComboBox;
import us.mn.state.dot.tms.ActionPlan;
import us.mn.state.dot.tms.PlanPhase;
import us.mn.state.dot.tms.client.gate.GateArmConfirm;
import us.mn.state.dot.tms.client.proxy.ProxyAction;
import us.mn.state.dot.tms.utils.I18N;

/**
 * This action changes the phase of an action plan.
 *
 * @author Douglas Lau
 * @author John L. Stanley - SRF Consulting
 */
public class ChangePhaseAction extends ProxyAction<ActionPlan> {

	/** Combo box component */
	private final JComboBox<PlanPhase> cbx;

	/** Create a new action to change the phase of an action plan */
	public ChangePhaseAction(ActionPlan p, JComboBox<PlanPhase> c) {
		super("action.plan.phase.change", p);
		cbx = c;
	}

	/** Actually perform the action */
	@Override
	protected void doActionPerformed(ActionEvent e) {
		Object s = cbx.getSelectedItem();
		if (s instanceof PlanPhase) {
			PlanPhase pp = (PlanPhase) s;
			if (isConfirmed(pp))
				proxy.setPhase(pp);
			else
				resetPhase();
		}
	}

	/** Ask the operator to confirm a phase change, if required.
	 * @param pp Requested phase.
	 * @return true if the phase can be changed. */
	private boolean isConfirmed(PlanPhase pp) {
		if (pp == proxy.getPhase() || !GateArmConfirm.isRequired(proxy))
			return true;
		// Don't leave the list open behind the dialog
		cbx.setPopupVisible(false);
		GateArmConfirm gac = new GateArmConfirm(cbx, proxy, pp,
			String.format(I18N.get("gate.arm.confirm.phase"),
			pp.getName()))
		{
			protected boolean isSelected() {
				return isPlanSelected();
			}
			protected boolean isEnabled() {
				return cbx.isEnabled();
			}
		};
		return gac.confirm();
	}

	/** Check if the combo box is still for the same plan.  It gets a new
	 * action when the plan or its phase changes. */
	private boolean isPlanSelected() {
		Action a = cbx.getAction();
		return (a instanceof ChangePhaseAction) &&
		       ((ChangePhaseAction) a).proxy == proxy;
	}

	/** Put the combo box back to the current phase of the plan.  This is
	 * done on the model, since it might not contain the phase. */
	private void resetPhase() {
		if (isPlanSelected())
			cbx.getModel().setSelectedItem(proxy.getPhase());
	}
}
