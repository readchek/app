import { expect, test } from "bun:test"
import { createRoot, createSignal } from "solid-js"
import { createResource } from "./resource.ts"

const settle = () => new Promise((resolve) => setTimeout(resolve, 0))

test("latest keeps the last answer after a later load fails, and reading throws", async () => {
  await createRoot(async (dispose) => {
    const [source, setSource] = createSignal(1)
    const [value] = createResource(source, async (n) => {
      if (n === 2) throw new Error("unreachable")
      return n * 10
    })
    expect(value()).toBeUndefined()
    expect(value.latest).toBeUndefined()
    await settle()
    expect(value()).toBe(10)
    expect(value.latest).toBe(10)

    setSource(2)
    await settle()
    expect(value.state).toBe("errored")
    expect(value.error).toBeInstanceOf(Error)
    expect(value.latest).toBe(10)
    expect(() => value()).toThrow("unreachable")

    setSource(3)
    await settle()
    expect(value()).toBe(30)
    expect(value.latest).toBe(30)
    dispose()
  })
})

test("latest is undefined when the first load fails", async () => {
  await createRoot(async (dispose) => {
    const [value] = createResource(async () => {
      throw new Error("down")
    })
    await settle()
    expect(value.state).toBe("errored")
    expect(value.latest).toBeUndefined()
    dispose()
  })
})

test("options and mutate still work through the wrapper", async () => {
  await createRoot(async (dispose) => {
    const [value, { mutate }] = createResource(async () => 1, { initialValue: 0 })
    expect(value.latest).toBe(0)
    await settle()
    expect(value()).toBe(1)
    mutate(5)
    expect(value()).toBe(5)
    dispose()
  })
})
