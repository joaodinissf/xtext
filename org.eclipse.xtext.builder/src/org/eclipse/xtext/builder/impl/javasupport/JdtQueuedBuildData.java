/**
 * Copyright (c) 2013, 2026 itemis AG (http://www.itemis.eu) and others.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 * 
 * SPDX-License-Identifier: EPL-2.0
 */
package org.eclipse.xtext.builder.impl.javasupport;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.Set;

import org.eclipse.core.resources.IProject;
import org.eclipse.xtext.builder.impl.IQueuedBuildDataContribution;
import org.eclipse.xtext.common.types.ui.notification.JavaBuilderState;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.xbase.lib.Procedures.Procedure1;

import com.google.inject.Singleton;

/**
 * @author Anton Kosyakov - Initial contribution and API
 */
@Singleton
public class JdtQueuedBuildData implements IQueuedBuildDataContribution {

	private Collection<UnconfirmedStructuralChangesDelta> unconfirmedDeltas;

	private Collection<UnconfirmedStructuralChangesDelta> unconfirmedDeltasCopy;

	@Override
	public void reset() {
		unconfirmedDeltas = new ArrayList<>();
	}

	@Override
	public void reset(IProject project) {
		// no state of the Java builder is cached per project, each queued delta records it itself
	}

	/**
	 * Public for testing purpose
	 */
	public Collection<UnconfirmedStructuralChangesDelta> getUnconfirmedDeltas() {
		return unconfirmedDeltas;
	}

	@Override
	public boolean queueChange(IResourceDescription.Delta delta) {
		if (delta instanceof UnconfirmedStructuralChangesDelta) {
			UnconfirmedStructuralChangesDelta ucDelta = (UnconfirmedStructuralChangesDelta) delta;
			IProject project = ucDelta.getProject();
			JavaBuilderState state = JavaBuilderState.getLastBuiltState(project);
			ucDelta.setBuildNumber(state.getBuildNumber().intValue());
			ucDelta.setLastStructuralBuildTime(state.getLastStructuralBuildTime().longValue());
			unconfirmedDeltas.add(ucDelta);
			return true;
		}
		return false;
	}

	@Override
	public boolean needsRebuild(IProject project, Collection<IResourceDescription.Delta> deltas) {
		JavaBuilderState newState = JavaBuilderState.getLastBuiltState(project);
		long lastStructuralBuildTime = newState.getLastStructuralBuildTime().longValue();

		Procedure1<UnconfirmedStructuralChangesDelta> processor = (delta) -> {
			// The structurally changed types of the Java builder state are kept until the next structural build.
			// They only tell something about this delta if that build happened after the delta was queued.
			if (delta.getLastStructuralBuildTime() != lastStructuralBuildTime) {
				Set<QualifiedName> structurallyChangedTypes = newState.getStructurallyChangedTypes();
				if (namesIntersect(delta.getNew(), structurallyChangedTypes) //
						|| namesIntersect(delta.getOld(), structurallyChangedTypes)) {
					deltas.add(delta);
				}
			}
		};

		return doNeedRebuild(newState, processor);
	}

	protected boolean doNeedRebuild(JavaBuilderState javaBuilderState, Procedure1<? super UnconfirmedStructuralChangesDelta> processor) {
		Iterator<UnconfirmedStructuralChangesDelta> ucDeltas = unconfirmedDeltas.iterator();
		int buildNumber = javaBuilderState.getBuildNumber().intValue();
		long lastStructuralBuildTime = javaBuilderState.getLastStructuralBuildTime().longValue();
		IProject project = javaBuilderState.getProject();
		boolean result = false;

		/*
		 * Unconfirmed deltas have been recorded meaning there were some changes detected and announced as IJavaElementDeltas.
		 * These could have been caused by edits to Java files or code generation. // TODO is the second part true?
		 * 
		 * All unconfirmed deltas are being processed and the ones belonging to the current project are being selected.
		 * 
		 * If there are deltas and the JDT build state is still the one from the time they were queued, a rebuild is necessary
		 * for the current project to confirm the deltas.
		 * 
		 * If the JDT build state has changed, the deltas can be confirmed or discarded, effectively emptying the unconfirmed
		 * delta queue for the current project. A full build of the Java builder starts counting from zero again, so the
		 * build number alone does not tell: two full builds in a row both have the number zero, but a new structural build
		 * time.
		 * 
		 * A JDT build state that is gone, after a clean or a failed build of the Java builder, counts as changed, too. The
		 * full build that follows does not report which types changed, so there is nothing left to confirm.
		 * 
		 * Assuming we have a build configuration for the current project of the shape:
		 * 1. XtextBuilder
		 * 2. JdtBuilder
		 * and there are unconfirmed deltas present when the XtextBuilder starts.
		 * It will trigger requestProjectsRebuild(List.of(thisProject)).
		 * The JDT builder will run and increase the builder number.
		 * The next build round will now allow to confirm or discard all deltas for this project.
		 * 
		 * Assuming we have a build configuration for the current project of the shape:
		 * 1. JdtBuilder
		 * 2. XtextBuilder
		 * and there are unconfirmed deltas present when the JdtBuilder starts.
		 * The JDT builder will run and increase the builder number.
		 * The XtextBuilder will now allow to confirm or discard all deltas for this project. A rebuild is not necessary.
		 */
		while (ucDeltas.hasNext()) {
			UnconfirmedStructuralChangesDelta ucDelta = ucDeltas.next();
			if (ucDelta.getProject().equals(project)) {
				if (ucDelta.getBuildNumber() != buildNumber || ucDelta.getLastStructuralBuildTime() != lastStructuralBuildTime) {
					ucDeltas.remove();
					if (processor != null) {
						processor.apply(ucDelta);
					}
				} else {
					result = true;
				}
			}
		}
		return result;
	}

	protected boolean namesIntersect(IResourceDescription resourceDescription, Set<QualifiedName> names) {
		if (resourceDescription == null) {
			return false;
		}
		for (IEObjectDescription objectDescription : resourceDescription.getExportedObjects()) {
			if (names.contains(objectDescription.getQualifiedName())) {
				return true;
			}
		}
		return false;
	}

	@Override
	public void createCheckpoint() {
		unconfirmedDeltasCopy = new ArrayList<>(unconfirmedDeltas);
	}

	@Override
	public void discardCheckpoint() {
		unconfirmedDeltasCopy = null;
	}

	@Override
	public void rollback() {
		unconfirmedDeltas.clear();
		unconfirmedDeltas.addAll(unconfirmedDeltasCopy);
	}
}
