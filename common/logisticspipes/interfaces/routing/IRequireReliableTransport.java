/**
 * Copyright (c) Krapht, 2011
 * "LogisticsPipes" is distributed under the terms of the Minecraft Mod Public
 * License 1.0, or MMPL. Please check the contents of the license located in
 * http://www.mod-buildcraft.com/MMPL-1.0.txt
 */

package logisticspipes.interfaces.routing;

import logisticspipes.utils.item.ItemIdentifierStack;

public interface IRequireReliableTransport {

	void itemLost(ItemIdentifierStack item, IAdditionalTargetInformation info);

	void itemArrived(ItemIdentifierStack item, IAdditionalTargetInformation info);

	/**
	 * Something ordered before the world was saved is still going to come.
	 */
	default void itemExpected(ItemIdentifierStack item, IAdditionalTargetInformation info) {}

}
