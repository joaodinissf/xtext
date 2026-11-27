/*******************************************************************************
 * Copyright (c) 2026 Avaloq Group AG.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
// Generated with Anthropic Claude Fable 5.2
package org.eclipse.xtext.common.types.ui.notification;

import static org.eclipse.xtext.ui.testing.util.IResourcesSetupUtil.*;
import static org.eclipse.xtext.ui.testing.util.JavaProjectSetupUtil.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.core.resources.ICommand;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IWorkspaceDescription;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Path;
import org.eclipse.emf.ecore.EValidator;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.xtext.resource.IResourceDescription;
import org.eclipse.xtext.ui.XtextProjectHelper;
import org.eclipse.xtext.ui.shared.Access;
import org.eclipse.xtext.ui.testing.util.IResourcesSetupUtil;
import org.eclipse.xtext.util.StringInputStream;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

/**
 * A resource that refers to a Java type is rebuilt when the type changes structurally, and only then.
 *
 * See https://github.com/eclipse-xtext/xtext/issues/2467
 *
 * @author Joao Dinis Ferreira - Initial contribution and API
 */
public class RebuildOnJavaChangesTest extends Assert implements IResourceDescription.Event.Listener {

	private static final String PROJECT = "RebuildOnJavaChangesTest";

	private static final String REQUIRED_PROJECT = "RebuildOnJavaChangesTestRequired";

	private static final String EXTENSION = ".typesAssistTest";

	private final AtomicInteger rebuilds = new AtomicInteger();

	private IJavaProject project;

	private IFile referringFile;

	private String[] projectBuildOrder;

	@Before
	public void setUp() throws Exception {
		projectBuildOrder = ResourcesPlugin.getWorkspace().getDescription().getBuildOrder();
		project = createJavaProject(PROJECT);
		addNature(project.getProject(), XtextProjectHelper.NATURE_ID);
		Access.getIBuilderState().get().addListener(this);
	}

	@After
	public void tearDown() throws Exception {
		Access.getIBuilderState().get().removeListener(this);
		setProjectBuildOrder(projectBuildOrder);
		root().getProject(PROJECT).delete(true, null);
		root().getProject(REQUIRED_PROJECT).delete(true, null);
		reallyWaitForAutoBuild();
	}

	@Override
	public void descriptionsChanged(IResourceDescription.Event event) {
		for (IResourceDescription.Delta delta : event.getDeltas()) {
			if (referringFile != null && delta.getUri().isPlatformResource()
					&& referringFile.getFullPath().equals(new Path(delta.getUri().toPlatformString(true)))) {
				rebuilds.incrementAndGet();
			}
		}
	}

	@Test
	public void testXtextBuilderFirst() throws Exception {
		setBuilderOrder(XtextProjectHelper.BUILDER_ID, JavaCore.BUILDER_ID);
		assertRebuiltOnStructuralChangesOnly(createReferredType(PROJECT));
	}

	@Test
	public void testJavaBuilderFirst() throws Exception {
		setBuilderOrder(JavaCore.BUILDER_ID, XtextProjectHelper.BUILDER_ID);
		assertRebuiltOnStructuralChangesOnly(createReferredType(PROJECT));
	}

	@Test
	public void testTypeInRequiredProject() throws Exception {
		IJavaProject requiredProject = createJavaProject(REQUIRED_PROJECT);
		addProjectReference(project, requiredProject);
		setProjectBuildOrder(REQUIRED_PROJECT, PROJECT);
		assertRebuiltOnStructuralChangesOnly(createReferredType(REQUIRED_PROJECT));
	}

	@Test
	public void testTypeInRequiredXtextProject() throws Exception {
		IJavaProject requiredProject = createJavaProject(REQUIRED_PROJECT);
		addNature(requiredProject.getProject(), XtextProjectHelper.NATURE_ID);
		addProjectReference(project, requiredProject);
		setProjectBuildOrder(REQUIRED_PROJECT, PROJECT);
		assertRebuiltOnStructuralChangesOnly(createReferredType(REQUIRED_PROJECT));
	}

	private void assertRebuiltOnStructuralChangesOnly(IFile javaFile) throws Exception {
		referringFile = IResourcesSetupUtil.createFile(new Path(PROJECT + "/src/referring" + EXTENSION), "default pack.Referred");
		waitForBuild();
		assertEquals(0, referringFile.findMarkers(EValidator.MARKER, true, IResource.DEPTH_INFINITE).length);

		assertEquals("method body changed", 0, rebuildsAfterChange(javaFile, source("", "return 2;")));
		assertEquals("field added", 1, rebuildsAfterChange(javaFile, source("public int added;", "return 2;")));
		assertEquals("method body changed after a structural change", 0,
				rebuildsAfterChange(javaFile, source("public int added;", "return 3;")));
		assertEquals("touched after a structural change", 0, rebuildsAfterChange(javaFile, null));
		assertEquals("touched again", 0, rebuildsAfterChange(javaFile, null));
		assertEquals("another field added", 1,
				rebuildsAfterChange(javaFile, source("public int added; public int addedToo;", "return 3;")));
		assertEquals("method body changed after another structural change", 0,
				rebuildsAfterChange(javaFile, source("public int added; public int addedToo;", "return 4;")));
		assertEquals("field removed", 1, rebuildsAfterChange(javaFile, source("public int addedToo;", "return 4;")));
	}

	/**
	 * @param newSource the new source of the file, or <code>null</code> to touch it
	 */
	private int rebuildsAfterChange(IFile javaFile, String newSource) throws CoreException {
		rebuilds.set(0);
		if (newSource == null) {
			javaFile.touch(monitor());
		} else {
			javaFile.setContents(new StringInputStream(newSource), true, false, monitor());
		}
		waitForBuild();
		return rebuilds.get();
	}

	private IFile createReferredType(String projectName) throws Exception {
		IFile result = IResourcesSetupUtil.createFile(new Path(projectName + "/src/pack/Referred.java"), source("", "return 1;"));
		waitForBuild();
		return result;
	}

	private String source(String members, String body) {
		return "package pack;\n"
				+ "public class Referred {\n"
				+ "	" + members + "\n"
				+ "	public int foo() {\n"
				+ "		" + body + "\n"
				+ "	}\n"
				+ "}\n";
	}

	/**
	 * The workspace does not always notice that the order of the projects changed with the class path.
	 */
	private void setProjectBuildOrder(String... projectNames) throws CoreException {
		IWorkspaceDescription description = ResourcesPlugin.getWorkspace().getDescription();
		description.setBuildOrder(projectNames);
		ResourcesPlugin.getWorkspace().setDescription(description);
	}

	private void setBuilderOrder(String... builderIds) throws CoreException {
		IProject p = project.getProject();
		IProjectDescription description = p.getDescription();
		List<ICommand> ordered = new ArrayList<>();
		List<ICommand> others = new ArrayList<>();
		for (String builderId : builderIds) {
			for (ICommand command : description.getBuildSpec()) {
				if (builderId.equals(command.getBuilderName())) {
					ordered.add(command);
				}
			}
		}
		for (ICommand command : description.getBuildSpec()) {
			if (!ordered.contains(command)) {
				others.add(command);
			}
		}
		assertEquals(builderIds.length, ordered.size());
		ordered.addAll(others);
		description.setBuildSpec(ordered.toArray(new ICommand[0]));
		p.setDescription(description, monitor());
		waitForBuild();
	}
}
