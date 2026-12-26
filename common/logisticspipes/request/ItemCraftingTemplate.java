/*
 * Copyright (c) Krapht, 2011
 * "LogisticsPipes" is distributed under the terms of the Minecraft Mod Public
 * License 1.0, or MMPL. Please check the contents of the license located in
 * http://www.mod-buildcraft.com/MMPL-1.0.txt
 */

package logisticspipes.request;

import logisticspipes.interfaces.routing.ICraftItems;
import logisticspipes.request.resources.IResource;
import logisticspipes.request.resources.ItemResource;
import logisticspipes.routing.LogisticsPromise;
import logisticspipes.routing.order.IOrderInfoProvider.ResourceType;
import logisticspipes.utils.item.ItemIdentifierStack;

public class ItemCraftingTemplate extends CraftingTemplate {

	protected ItemIdentifierStack result;
	protected ICraftItems crafter;

	public ItemCraftingTemplate(ItemIdentifierStack result, ICraftItems crafter, int priority) {
		super(crafter, priority);
		this.result = result;
		this.crafter = crafter;
	}

	@Override
	ItemIdentifierStack getResult() {
		return result;
	}

	@Override
	public LogisticsPromise generatePromise(int nResultSets) {
		return new LogisticsPromise(result.getItem(), result.getStackSize() * nResultSets, crafter, ResourceType.CRAFTING);
	}

	//TODO: refactor so that other classes don't reach through the template to the crafter.
	// needed to get the crafter todo, in order to sort
	@Override
	public ICraftItems getCrafter() {
		return crafter;
	}

	@Override
	public boolean canCraft(IResource type) {
		return type.matches(result.getItem(), IResource.MatchSettings.NORMAL);
	}

	@Override
	public IResource getResultItem() {
		return new ItemResource(result, null);
	}
}
