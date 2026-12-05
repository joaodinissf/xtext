/*******************************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.eclipse.xtext.common.types.access.jdt;

import static org.junit.Assert.*;

import java.util.HashMap;
import java.util.Map;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.emf.common.notify.Notifier;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.IType;
import org.eclipse.jdt.core.JavaModelException;
import org.eclipse.xtext.common.types.JvmGenericType;
import org.eclipse.xtext.common.types.JvmType;
import org.eclipse.xtext.common.types.TypesFactory;
import org.eclipse.xtext.common.types.access.impl.IndexedJvmTypeAccess;
import org.eclipse.xtext.resource.impl.ResourceDescriptionsProvider;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Tests that a {@link JdtTypeProvider} of a builder resource set searches the Java project only once for a type
 * that the project does not contain.
 */
public class JdtTypeProviderMissCacheTest {

	private static final String MISSING = "org.eclipse.xtext.doesnotexist.Missing";

	private MockJavaProjectProvider projectProvider;

	private IndexStub index;

	@BeforeClass
	public static void createMockJavaProject() throws Exception {
		MockJavaProjectProvider.setUp();
	}

	@Before
	public void setUp() {
		projectProvider = new MockJavaProjectProvider();
		index = new IndexStub();
	}

	@Test
	public void testRepeatedMissSearchesOnce() {
		CountingJdtTypeProvider typeProvider = newTypeProvider(newBuilderResourceSet());
		assertNull(typeProvider.findTypeByName(MISSING));
		assertEquals(1, typeProvider.primarySearches);
		assertEquals(1, typeProvider.secondarySearches);
		assertNull(typeProvider.findTypeByName(MISSING));
		assertNull(typeProvider.findTypeByName(MISSING, true));
		assertEquals(1, typeProvider.primarySearches);
		assertEquals(1, typeProvider.secondarySearches);
	}

	@Test
	public void testOtherResourceSetsDoNotRememberMisses() {
		CountingJdtTypeProvider typeProvider = newTypeProvider(new ResourceSetImpl());
		assertNull(typeProvider.findTypeByName(MISSING));
		assertNull(typeProvider.findTypeByName(MISSING));
		assertEquals(2, typeProvider.primarySearches);
		assertEquals(2, typeProvider.secondarySearches);
	}

	@Test
	public void testNothingIsRememberedOrSkippedWhileIndexing() {
		CountingJdtTypeProvider typeProvider = newTypeProvider(newBuilderResourceSet());
		index.indexing = true;
		assertNull(typeProvider.findTypeByName(MISSING));
		assertNull(typeProvider.findTypeByName(MISSING));
		assertEquals(2, typeProvider.primarySearches);
		index.indexing = false;
		assertNull(typeProvider.findTypeByName(MISSING));
		assertEquals(3, typeProvider.primarySearches);
		assertNull(typeProvider.findTypeByName(MISSING));
		assertEquals(3, typeProvider.primarySearches);
		index.indexing = true;
		assertNull(typeProvider.findTypeByName(MISSING));
		assertEquals(4, typeProvider.primarySearches);
	}

	@Test
	public void testTypeThatEntersTheIndexAfterAMissIsFound() {
		CountingJdtTypeProvider typeProvider = newTypeProvider(newBuilderResourceSet());
		assertNull(typeProvider.findTypeByName(MISSING));
		JvmGenericType indexed = TypesFactory.eINSTANCE.createJvmGenericType();
		new ResourceImpl(URI.createURI("dummy:/indexed")).getContents().add(indexed);
		index.types.put(URI.createURI("java:/Objects/" + MISSING + "#" + MISSING), indexed);
		assertSame(indexed, typeProvider.findTypeByName(MISSING));
		assertEquals(1, typeProvider.primarySearches);
	}

	@Test
	public void testMissIsRememberedPerTopLevelType() {
		CountingJdtTypeProvider typeProvider = newTypeProvider(newBuilderResourceSet());
		assertNull(typeProvider.findTypeByName(MISSING + "$Inner"));
		assertEquals(1, typeProvider.primarySearches);
		assertNull(typeProvider.findTypeByName(MISSING + "$Other"));
		assertNull(typeProvider.findTypeByName(MISSING));
		assertEquals(1, typeProvider.primarySearches);
	}

	@Test
	public void testMissingNestedTypeDoesNotHideItsSiblings() {
		CountingJdtTypeProvider typeProvider = newTypeProvider(newBuilderResourceSet());
		assertNull(typeProvider.findTypeByName("java.util.Map$Missing"));
		JvmType entry = typeProvider.findTypeByName("java.util.Map$Entry");
		assertNotNull(entry);
		assertEquals("java.util.Map$Entry", entry.getIdentifier());
		assertNotNull(typeProvider.findTypeByName("java.util.Map"));
	}

	@Test
	public void testMirrorLookupSharesTheMisses() {
		CountingJdtTypeProvider typeProvider = newTypeProvider(newBuilderResourceSet());
		URI uri = URI.createURI("java:/Objects/" + MISSING);
		assertNull(typeProvider.createMirror(uri));
		assertEquals(1, typeProvider.primarySearches);
		assertNull(typeProvider.createMirror(uri));
		assertNull(typeProvider.findTypeByName(MISSING));
		assertEquals(1, typeProvider.primarySearches);
		assertEquals(1, typeProvider.secondarySearches);
	}

	@Test
	public void testEveryResourceSetStartsWithoutMisses() {
		assertNull(newTypeProvider(newBuilderResourceSet()).findTypeByName(MISSING));
		CountingJdtTypeProvider typeProvider = newTypeProvider(newBuilderResourceSet());
		assertNull(typeProvider.findTypeByName(MISSING));
		assertEquals(1, typeProvider.primarySearches);
	}

	@Test
	public void testTypeAddedToTheProjectIsFoundByTheNextResourceSet() throws Exception {
		projectProvider.setUseSource(true);
		String typeName = "AddedAfterMiss";
		CountingJdtTypeProvider typeProvider = newTypeProvider(newBuilderResourceSet());
		assertNull(typeProvider.findTypeByName(typeName));
		IJavaProject project = projectProvider.getJavaProject(null);
		IFile file = MockJavaProjectProvider.createFile(typeName + ".java", project.getProject().getFolder("src"),
				"public class " + typeName + " {}");
		try {
			assertNull(typeProvider.findTypeByName(typeName));
			assertEquals(1, typeProvider.primarySearches);
			assertNotNull(newTypeProvider(newBuilderResourceSet()).findTypeByName(typeName));
		} finally {
			delete(file);
		}
	}

	private static void delete(IFile file) throws CoreException {
		file.delete(true, new NullProgressMonitor());
	}

	private static ResourceSet newBuilderResourceSet() {
		ResourceSet resourceSet = new ResourceSetImpl();
		resourceSet.getLoadOptions().put(ResourceDescriptionsProvider.NAMED_BUILDER_SCOPE, Boolean.TRUE);
		return resourceSet;
	}

	private CountingJdtTypeProvider newTypeProvider(ResourceSet resourceSet) {
		return new CountingJdtTypeProvider(projectProvider.getJavaProject(resourceSet), resourceSet, index);
	}

	private static class CountingJdtTypeProvider extends JdtTypeProvider {

		private int primarySearches;

		private int secondarySearches;

		CountingJdtTypeProvider(IJavaProject javaProject, ResourceSet resourceSet, IndexedJvmTypeAccess index) {
			super(javaProject, resourceSet, index);
		}

		@Override
		protected IType findPrimaryType(String packageName, String typeName) throws JavaModelException {
			primarySearches++;
			return super.findPrimaryType(packageName, typeName);
		}

		@Override
		protected IType findSecondaryType(String packageName, String typeName) throws JavaModelException {
			secondarySearches++;
			return super.findSecondaryType(packageName, typeName);
		}
	}

	private static class IndexStub extends IndexedJvmTypeAccess {

		private final Map<URI, EObject> types = new HashMap<>();

		private boolean indexing;

		@Override
		public boolean isIndexingPhase(Notifier notifier) {
			return indexing;
		}

		@Override
		public EObject getIndexedJvmType(URI javaObjectURI, ResourceSet resourceSet, boolean throwShadowedException) {
			return types.get(javaObjectURI);
		}
	}
}
