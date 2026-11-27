/*******************************************************************************
 * Copyright (c) 2026 Avaloq Group AG.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
// Generated with Anthropic Claude Fable 5.2
package org.eclipse.xtext.builder.impl;

import static org.junit.Assert.*;

import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.jdt.core.ElementChangedEvent;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.xtext.builder.impl.javasupport.BuilderDeltaConverter;
import org.eclipse.xtext.builder.impl.javasupport.JavaChangeQueueFiller;
import org.eclipse.xtext.builder.impl.javasupport.JdtQueuedBuildData;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.ui.resource.IStorage2UriMapper;
import org.eclipse.xtext.util.StringInputStream;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.google.inject.Inject;

/**
 * Changes to a Java type are only confirmed as structural changes if the Java builder reported a structural change
 * for that type since the change was queued.
 *
 * See https://github.com/eclipse-xtext/xtext/issues/2467
 *
 * @author Joao Dinis Ferreira - Initial contribution and API
 */
public class JdtQueuedBuildDataTest extends AbstractBuilderTest {

	private static final String PROJECT_NAME = "JdtQueuedBuildDataTest";

	@Inject
	private IStorage2UriMapper mapper;

	@Inject
	private BuilderDeltaConverter converter;

	private JdtQueuedBuildData unconfirmed;

	private QueuedBuildData queuedBuildData;

	private JavaChangeQueueFiller queueFiller;

	private IProject project;

	private IFile file;

	@Before
	public void setUp() throws Exception {
		project = createJavaProject(PROJECT_NAME).getProject();
		file = createFile(PROJECT_NAME + "/src/p/Foo.java", source("", "return 1;"));
		build();
		unconfirmed = new JdtQueuedBuildData();
		queuedBuildData = new QueuedBuildData(mapper, unconfirmed);
		queueFiller = new JavaChangeQueueFiller(queuedBuildData, converter);
		JavaCore.addElementChangedListener(queueFiller, ElementChangedEvent.POST_CHANGE);
	}

	@After
	public void tearDown() {
		JavaCore.removeElementChangedListener(queueFiller);
	}

	@Test
	public void testStructuralChangeIsConfirmed() throws Exception {
		assertEquals(Set.of("p.Foo"), changeStructure());
	}

	@Test
	public void testSecondStructuralChangeIsConfirmed() throws Exception {
		changeStructure();
		file.setContents(new StringInputStream(source("public int added; public int addedToo;", "return 1;")), true, false,
				monitor());
		assertEquals(Set.of("p.Foo"), buildAndGetConfirmedTypes());
	}

	@Test
	public void testTouchAfterStructuralChangeIsNotConfirmed() throws Exception {
		assertEquals(Set.of("p.Foo"), changeStructure());
		file.touch(monitor());
		assertIsQueued();
		assertEquals(Set.of(), buildAndGetConfirmedTypes());
	}

	@Test
	public void testMethodBodyChangeAfterStructuralChangeIsNotConfirmed() throws Exception {
		assertEquals(Set.of("p.Foo"), changeStructure());
		file.setContents(new StringInputStream(source("public int added;", "return 2;")), true, false, monitor());
		assertIsQueued();
		assertEquals(Set.of(), buildAndGetConfirmedTypes());
	}

	@Test
	public void testRepeatedTouchesAfterStructuralChangeAreNotConfirmed() throws Exception {
		changeStructure();
		for (int i = 0; i < 3; i++) {
			file.touch(monitor());
			assertIsQueued();
			assertEquals("touch " + i, Set.of(), buildAndGetConfirmedTypes());
		}
	}

	@Test
	public void testChangeRequestsRebuildUntilJavaBuilderRan() throws Exception {
		// the Java builder has already run once since a change was queued
		file.setContents(new StringInputStream(source("", "return 2;")), true, false, monitor());
		buildAndGetConfirmedTypes();
		workspace.disableAutobuild(() -> {
			try {
				file.setContents(new StringInputStream(source("public int added;", "return 2;")), true, false, monitor());
			} catch (CoreException e) {
				throw new RuntimeException(e);
			}
			assertTrue("the Java builder has not seen the change yet", queuedBuildData.needRebuild(project));
			assertEquals(Set.of(), exportedNames(queuedBuildData.getAndRemovePendingDeltas()));
		});
		assertEquals(Set.of("p.Foo"), buildAndGetConfirmedTypes());
	}

	@Test
	public void testCleanBuildDiscardsQueuedChange() throws Exception {
		changeStructure();
		workspace.disableAutobuild(() -> {
			try {
				file.touch(monitor());
			} catch (CoreException e) {
				throw new RuntimeException(e);
			}
			assertIsQueued();
			// a clean build removes the state of the Java builder
			cleanBuild();
			assertFalse("a change is not kept once the state of the Java builder is gone", queuedBuildData.needRebuild(project));
			assertTrue(unconfirmed.getUnconfirmedDeltas().isEmpty());
			assertEquals(Set.of(), exportedNames(queuedBuildData.getAndRemovePendingDeltas()));
		});
	}

	@Test
	public void testFullBuildAfterFullBuildProcessesQueuedChange() throws Exception {
		workspace.disableAutobuild(() -> {
			// every full build of the Java builder has the build number zero
			fullBuild();
			try {
				file.touch(monitor());
			} catch (CoreException e) {
				throw new RuntimeException(e);
			}
			assertIsQueued();
			fullBuild();
			assertFalse("the Java builder has processed all queued changes", queuedBuildData.needRebuild(project));
			assertTrue(unconfirmed.getUnconfirmedDeltas().isEmpty());
			assertEquals(Set.of(), exportedNames(queuedBuildData.getAndRemovePendingDeltas()));
		});
	}

	@Test
	public void testOnlyStructurallyChangedTypeIsConfirmed() throws Exception {
		IFile other = createFile(PROJECT_NAME + "/src/p/Bar.java", "package p;\npublic class Bar {\n}\n");
		buildAndGetConfirmedTypes();
		workspace.disableAutobuild(() -> {
			try {
				file.setContents(new StringInputStream(source("public int added;", "return 1;")), true, false, monitor());
				other.touch(monitor());
			} catch (CoreException e) {
				throw new RuntimeException(e);
			}
			assertEquals(Set.of("p.Bar", "p.Foo"), exportedNames(unconfirmed.getUnconfirmedDeltas()));
			assertEquals(Set.of("p.Foo"), buildAndGetConfirmedTypes());
		});
	}

	@Test
	public void testStructuralChangeIsConfirmedAgainAfterRollback() throws Exception {
		file.setContents(new StringInputStream(source("public int added;", "return 1;")), true, false, monitor());
		build();
		assertEquals(Set.of("p.Foo"), confirmedTypesOfCanceledBuild());
		assertEquals(Set.of("p.Foo"), buildAndGetConfirmedTypes());
	}

	@Test
	public void testTouchAfterStructuralChangeIsNotConfirmedAfterRollback() throws Exception {
		changeStructure();
		file.touch(monitor());
		build();
		assertEquals(Set.of(), confirmedTypesOfCanceledBuild());
		assertEquals(Set.of(), buildAndGetConfirmedTypes());
	}

	/**
	 * The builder creates a checkpoint before it processes the queued changes and rolls back if the build is canceled.
	 */
	private Set<String> confirmedTypesOfCanceledBuild() {
		queuedBuildData.createCheckpoint();
		assertFalse("the Java builder has processed all queued changes", queuedBuildData.needRebuild(project));
		Set<String> result = exportedNames(queuedBuildData.getAndRemovePendingDeltas());
		queuedBuildData.rollback();
		queuedBuildData.discardCheckpoint();
		assertIsQueued();
		return result;
	}

	private void assertIsQueued() {
		assertFalse("the change is queued", unconfirmed.getUnconfirmedDeltas().isEmpty());
	}

	private Set<String> changeStructure() throws Exception {
		file.setContents(new StringInputStream(source("public int added;", "return 1;")), true, false, monitor());
		return buildAndGetConfirmedTypes();
	}

	private Set<String> buildAndGetConfirmedTypes() {
		build();
		assertFalse("the Java builder has processed all queued changes", queuedBuildData.needRebuild(project));
		return exportedNames(queuedBuildData.getAndRemovePendingDeltas());
	}

	private Set<String> exportedNames(Collection<? extends IResourceDescription.Delta> deltas) {
		Set<String> result = new TreeSet<>();
		for (IResourceDescription.Delta delta : deltas) {
			addExportedNames(delta.getOld(), result);
			addExportedNames(delta.getNew(), result);
		}
		return result;
	}

	private void addExportedNames(IResourceDescription description, Set<String> result) {
		if (description != null) {
			for (IEObjectDescription exported : description.getExportedObjects()) {
				result.add(exported.getName().toString());
			}
		}
	}

	private String source(String members, String body) {
		return "package p;\n"
				+ "public class Foo {\n"
				+ "	" + members + "\n"
				+ "	public int foo() {\n"
				+ "		" + body + "\n"
				+ "	}\n"
				+ "}\n";
	}
}
