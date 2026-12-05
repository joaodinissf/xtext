/*******************************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.eclipse.xtext.builder.impl;

import static org.junit.Assert.*;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.xtext.common.types.JvmType;
import org.eclipse.xtext.common.types.access.jdt.JdtTypeProvider;
import org.eclipse.xtext.resource.ResourceSetContext;
import org.eclipse.xtext.ui.XtextProjectHelper;
import org.eclipse.xtext.util.StringInputStream;
import org.junit.Before;
import org.junit.Test;

/**
 * A builder participant looks up a Java type that does not exist, writes its compilation unit, and looks it up again in
 * the same build. The type provider of the build's resource set, which remembers missing types, has to answer like one
 * that does not.
 */
public class JavaTypeAddedDuringBuildTest extends AbstractParticipatingBuilderTest {

	private static final String GENERATED = "generated.Generated";

	private IJavaProject javaProject;

	private boolean builderResourceSet;
	private JvmType beforeRemembering;
	private JvmType beforeNotRemembering;
	private JvmType afterRemembering;
	private JvmType afterNotRemembering;

	@Before
	public void createProjectUnderTest() throws Exception {
		javaProject = createJavaProject("JavaTypeAddedDuringBuild");
		addNature(javaProject.getProject(), XtextProjectHelper.NATURE_ID);
		build();
	}

	@Override
	public void build(IBuildContext context, IProgressMonitor monitor) throws CoreException {
		super.build(context, monitor);
		if (!isLogging() || getInvocationCount() != 1) {
			return;
		}
		builderResourceSet = ResourceSetContext.get(context.getResourceSet()).isBuilder();
		JdtTypeProvider remembering = new JdtTypeProvider(javaProject, context.getResourceSet());
		JdtTypeProvider notRemembering = new JdtTypeProvider(javaProject, new ResourceSetImpl());
		beforeRemembering = remembering.findTypeByName(GENERATED);
		beforeNotRemembering = notRemembering.findTypeByName(GENERATED);

		IFolder folder = javaProject.getProject().getFolder("src").getFolder("generated");
		folder.create(true, true, monitor);
		folder.getFile("Generated.java").create(new StringInputStream("package generated; public class Generated {}"), true, monitor);

		afterRemembering = remembering.findTypeByName(GENERATED);
		afterNotRemembering = notRemembering.findTypeByName(GENERATED);
	}

	@Test
	public void testTypeWrittenByAParticipantIsSeenAsWithoutRememberedMisses() throws Exception {
		IFile file = javaProject.getProject().getFolder("src").getFile("Foo" + F_EXT);
		startLogging();
		file.create(new StringInputStream("object Foo"), true, monitor());
		build();
		assertTrue(0 < getInvocationCount());
		assertTrue(builderResourceSet);
		assertNull(beforeRemembering);
		assertNull(beforeNotRemembering);
		// JDT learns about the new compilation unit only after the build
		assertNull(afterNotRemembering);
		assertNull(afterRemembering);

		stopLogging();
		assertNotNull(new JdtTypeProvider(javaProject, new ResourceSetImpl()).findTypeByName(GENERATED));
	}
}
